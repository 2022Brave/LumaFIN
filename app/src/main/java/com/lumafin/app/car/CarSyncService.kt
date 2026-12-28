package com.lumafin.app.car

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.luma.shared.carlink.*
import com.lumafin.app.MainActivity
import com.lumafin.app.ledger.*
import com.lumafin.app.ledger.Result
import com.lumafin.app.storage.SecureStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.concurrent.atomic.AtomicReference

data class ClientCarState(val running:Boolean=false,val connected:Boolean=false,val detail:String="Not connected",
    val obd:ObdSnapshot?=null,val receivedAt:Long=0,val roundTripMs:Long=0,val fuelSent:Int?=null,val fuelTotal:Int?=null,
    val recording:Boolean=false,val trip:TripTotals?=null,val priceMinor:Long?=null,val savedRevision:Long=0)
internal sealed interface TripCommand{
    data class Start(val priceMinor:Long?,val label:String):TripCommand
    data object Finish:TripCommand
}
object CarSync{
    internal val mutable=MutableStateFlow(ClientCarState())
    val state=mutable.asStateFlow()
    internal val commands=AtomicReference<TripCommand?>(null)
    @Volatile internal var owner:CarSyncService?=null
    fun connect(c:Context,peer:String,code:String,shareFuel:Boolean=false)=runCatching{
        require(!state.value.running&&CarPeers.permitted(c)&&CarPeers.list(c).any{it.address==peer}&&code.matches(Regex("[0-9]{6}")))
        ContextCompat.startForegroundService(c,Intent(c,CarSyncService::class.java).putExtra("peer",peer).putExtra("code",code).putExtra("shareFuel",shareFuel));true
    }.getOrDefault(false)
    fun disconnect(c:Context){c.stopService(Intent(c,CarSyncService::class.java))}
    fun startTrip(priceMinor:Long?,label:String)=state.value.connected&&!state.value.recording&&(priceMinor==null||priceMinor in 1..100000)&&commands.compareAndSet(null,TripCommand.Start(priceMinor,label.trim().take(120)))
    fun finishTrip()=state.value.recording&&commands.compareAndSet(null,TripCommand.Finish)
}

class CarSyncService:Service(){
    @Volatile private var stopping=false
    private var transport:CarLinkTransport?=null
    private var worker:Thread?=null
    override fun onBind(intent:Intent?)=null
    private fun publish(value:ClientCarState){if(CarSync.owner===this)CarSync.mutable.value=value}
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action=="stop"){stopSelf();return START_NOT_STICKY}
        if(worker!=null)return START_NOT_STICKY
        val peer=intent?.getStringExtra("peer").orEmpty()
        val code=intent?.getStringExtra("code").orEmpty()
        val shareFuel=intent?.getBooleanExtra("shareFuel",false)==true
        if(!CarPeers.permitted(this)||peer.isBlank()||!code.matches(Regex("[0-9]{6}"))){stopSelf();return START_NOT_STICKY}
        try{
            getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("car-sync","Car data sync",NotificationManager.IMPORTANCE_LOW))
            val open=PendingIntent.getActivity(this,530,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val stop=PendingIntent.getService(this,531,Intent(this,CarSyncService::class.java).setAction("stop"),PendingIntent.FLAG_IMMUTABLE)
            val notification=Notification.Builder(this,"car-sync").setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("LumaFIN · car sync").setContentText(if(shareFuel)"Fuel payments and read-only OBD data · tap to manage" else "Read-only OBD data · tap to manage")
                .setContentIntent(open).setOngoing(true).addAction(Notification.Action.Builder(null,"Stop",stop).build()).build()
            if(Build.VERSION.SDK_INT>=29)startForeground(530,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)else startForeground(530,notification)
        }catch(_:Exception){CarSync.mutable.value=ClientCarState(detail="Could not start sync; check Nearby devices permissions.");stopSelf();return START_NOT_STICKY}
        val link=CarLinkTransport();transport=link
        CarSync.owner=this;CarSync.commands.set(null)
        publish(ClientCarState(running=true,detail="Connecting to selected LumaOS"))
        worker=Thread({
            val store=SecureStore(this)
            var accumulator:CarTripAccumulator?=null
            var tripStartedWall=0L
            var price:Long?=null
            var tripLabel=""
            var lastReplyAt=0L
            var current=ClientCarState(running=true,detail="Connecting to selected LumaOS")
            fun update(v:ClientCarState){current=v;publish(v)}
            fun finish(now:Long){
                val a=accumulator?:return
                val totals=a.snapshot(now);accumulator=null
                val record=RecordedCarTrip(startedMs=tripStartedWall,endedMs=System.currentTimeMillis().coerceAtLeast(tripStartedWall),priceMinor=price,totals=totals,label=tripLabel)
                val saved=if(record.valid()&&(totals.speedCoverageMs>0||totals.fuelCoverageMs>0))runCatching{
                    store.transact{latest->
                        require(latest.carTrips.size<5000){"Trip history full"}
                        require(latest.vehicleTrips.none{overlapsRecordedJourney(it,record)}){"Overlaps a completed journey"}
                        Result(latest.copy(carTrips=latest.carTrips+record),Outcome.ADDED,"Car trip saved")
                    };true
                }.getOrDefault(false) else false
                update(current.copy(recording=false,trip=totals,priceMinor=price,
                    detail=if(saved)"Trip saved · observed data only" else if(totals.speedCoverageMs==0L&&totals.fuelCoverageMs==0L)"No usable trip measurements; not saved" else "Trip could not be saved",
                    savedRevision=if(saved)SystemClock.elapsedRealtime() else current.savedRevision))
            }
            try{
                val socket=link.connect(this,peer)
                val input=DataInputStream(socket.inputStream);val output=DataOutputStream(socket.outputStream)
                link.deadline(10000){CarLinkProtocol.write(output,CarLinkProtocol.Hello(code));require(CarLinkProtocol.read(input)==CarLinkProtocol.Ready)}
                if(stopping)return@Thread
                update(current.copy(connected=true,detail=if(shareFuel)"Connected · checking fuel payments" else "Connected · read-only OBD"))
                var lastSent:FuelBatch?=null;var pending:FuelBatch?=null;var nextLoad=0L
                while(!stopping){
                    val now=SystemClock.elapsedRealtime()
                    if(shareFuel&&now>=nextLoad){
                        // Never replace the head-unit snapshot with empty data after a ledger read failure.
                        val next=runCatching{exportCarFuel(store.load())}.getOrNull()
                        if(next!=null&&next!=lastSent)pending=next
                        nextLoad=now+30000
                    }
                    val sent=pending
                    val began=SystemClock.elapsedRealtime()
                    val reply=link.deadline(12000){
                        CarLinkProtocol.write(output,CarLinkProtocol.Request(sent))
                        CarLinkProtocol.read(input) as? CarLinkProtocol.Reply?:error("Unexpected car-link message")
                    }
                    val received=SystemClock.elapsedRealtime();lastReplyAt=received
                    if(sent!=null){
                        pending=null
                        if(reply.saved){lastSent=sent;update(current.copy(fuelSent=sent.payments.size,fuelTotal=sent.totalCount,detail="Fuel payments synced"))}
                        else update(current.copy(detail="Fuel sync not stored on head unit; will retry"))
                    }
                    when(val command=if(CarSync.owner===this)CarSync.commands.getAndSet(null)else null){
                        is TripCommand.Start->if(accumulator==null){
                            tripStartedWall=System.currentTimeMillis();price=command.priceMinor;tripLabel=command.label;accumulator=CarTripAccumulator(received)
                            update(current.copy(recording=true,priceMinor=price,trip=TripTotals(),detail="Recording observed OBD data"))
                        }
                        TripCommand.Finish->finish(received)
                        null->Unit
                    }
                    accumulator?.observe(reply.obd,received,received-began)
                    // Auto-save at the maximum duration rather than integrating indefinitely.
                    if(accumulator?.snapshot(received)?.durationMs?.let{it>=604799000L}==true)finish(received)
                    update(current.copy(obd=reply.obd,receivedAt=received,roundTripMs=received-began,
                        trip=accumulator?.snapshot(received)?:current.trip))
                    Thread.sleep(1000)
                }
            }catch(_:Exception){update(current.copy(connected=false,detail="Link ended · check pairing, code and Bluetooth"))}
            finally{
                link.close()
                // A dropped connection closes the current measurement segment; never extrapolate.
                if(accumulator!=null)finish(maxOf(SystemClock.elapsedRealtime(),lastReplyAt))
                update(current.copy(running=false,connected=false,obd=null,recording=false))
                if(!stopping)stopSelf()
            }
        },"LumaFIN-car-client").also{it.start()}
        return START_NOT_STICKY
    }
    override fun onDestroy(){
        stopping=true;transport?.close();transport=null
        // Leave the running flag until the worker has finalized any partial trip.
        if(CarSync.owner===this){
            CarSync.commands.set(null)
            val prev=CarSync.state.value
            if(worker==null)publish(prev.copy(running=false,connected=false,obd=null))
            else if(prev.running)publish(prev.copy(connected=false,obd=null,detail="Ending sync…"))
        }
        super.onDestroy()
    }
}

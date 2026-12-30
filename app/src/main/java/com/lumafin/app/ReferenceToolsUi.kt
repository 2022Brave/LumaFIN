package com.lumafin.app

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lumafin.app.ledger.ReferenceEstimates
import com.lumafin.app.ledger.ReferenceRate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import java.time.LocalDate
import javax.net.ssl.HttpsURLConnection

/** Only the user-selected ISO currency pair is sent. No transaction, amount,
 * timestamp, location or identifier enters the URL. No redirects or background polling. */
private object PublicRates {
    private fun parse(json:String,base:String):ReferenceRate {
        val row=JSONObject(json)
        require(row.getString("base")==base && row.getString("quote")=="INR")
        val date=LocalDate.parse(row.getString("date"))
        require(date<=LocalDate.now().plusDays(1) && date.year>=1990)
        return ReferenceRate(base,date,row.getString("rate").toBigDecimal())
    }
    private fun prefs(c:Context)=c.getSharedPreferences("public_reference_rates",Context.MODE_PRIVATE)
    fun cached(c:Context,base:String)=runCatching{parse(prefs(c).getString(base,"").orEmpty(),base)}.getOrNull()
    suspend fun fetch(c:Context,base:String):ReferenceRate=withContext(Dispatchers.IO) {
        require(base in ReferenceEstimates.currencies)
        val connection=URL("https://api.frankfurter.dev/v2/rate/$base/INR").openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects=false
            connection.connectTimeout=8000
            connection.readTimeout=8000
            connection.setRequestProperty("Accept","application/json")
            require(connection.responseCode==200)
            val raw=connection.inputStream.bufferedReader().use{reader->
                val buf=CharArray(4096)
                val result=StringBuilder()
                while(true){val n=reader.read(buf);if(n<0)break;require(result.length+n<=8192);result.append(buf,0,n)}
                result.toString()
            }
            val quote=parse(raw,base)
            // Store only public price data, not the user-entered currency amount.
            prefs(c).edit().putString(base,raw).apply()
            quote
        } finally {connection.disconnect()}
    }
}

@Composable internal fun CurrencyReferencePanel(){
    val context=LocalContext.current.applicationContext
    val scope=rememberCoroutineScope()
    var base by remember{mutableStateOf("USD")}
    var amount by remember{mutableStateOf("")}
    var result by remember{mutableStateOf(PublicRates.cached(context,base))}
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf(false)}
    Choice("Currency",ReferenceEstimates.currencies,base,{it}){if(!busy){base=it;result=PublicRates.cached(context,it);error=false}}
    OutlinedTextField(amount,{amount=it.take(14)},label={Text("Amount in $base (optional)")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),modifier=Modifier.fillMaxWidth())
    Text("Only the selected currency pair is requested from Frankfurter. Amounts stay on this device.",color=muted,style=MaterialTheme.typography.bodySmall)
    FinAction(onClick={
        val requested=base
        busy=true;error=false
        scope.launch{
            try{result=PublicRates.fetch(context,requested)}
            catch(e:CancellationException){throw e}
            catch(_:Exception){error=true}
            finally{busy=false}
        }
    },enabled=!busy,modifier=Modifier.fillMaxWidth()){
        if(busy){CircularProgressIndicator(Modifier.size(18.dp),strokeWidth=2.dp,color=heroInk);Spacer(Modifier.width(8.dp))}
        Text(if(busy)"Fetching public rate…" else "Refresh reference rate")
    }
    if(error) Text("Could not refresh. Any displayed rate is previously cached.",color=warm)
    result?.takeIf{it.base==base}?.let{rate->
        Text("1 $base ≈ ₹"+rate.rate.stripTrailingZeros().toPlainString(),color=cyan,style=MaterialTheme.typography.titleMedium)
        Text("Reference date: ${rate.date} · Frankfurter",color=muted,style=MaterialTheme.typography.bodySmall)
        val converted=ReferenceEstimates.number(amount)?.let{runCatching{rate.inr(it)}.getOrNull()}
        if(converted!=null)FinAmount(money(converted,"INR"),MaterialTheme.typography.headlineMedium,lime)
        else if(amount.isNotBlank())Text("Enter a valid nonnegative amount.",color=warm)
    }
    Text("Estimate only; card rates and fees may differ. No transactions or totals are edited.",color=muted,style=MaterialTheme.typography.bodySmall)
}

@Composable internal fun TripEstimatePanel(){
    var expanded by remember{mutableStateOf(false)}
    var distance by remember{mutableStateOf("")}
    var efficiency by remember{mutableStateOf("")}
    var price by remember{mutableStateOf("")}
    Panel {
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp).finPress{expanded=!expanded},verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
            Text("Trip fuel estimate",style=MaterialTheme.typography.titleLarge,modifier=Modifier.weight(1f));FinChevron(expanded)
        }
        AnimatedVisibility(expanded){
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text("Plan a journey using your own distance, measured or expected mileage and local petrol price.",color=muted,style=MaterialTheme.typography.bodySmall)
                listOf(Triple("Distance (km)",distance,{v:String->distance=v}),Triple("Efficiency (km/L)",efficiency,{v:String->efficiency=v}),Triple("Fuel price (₹/L)",price,{v:String->price=v})).forEach{(label,value,change)->
                    OutlinedTextField(value,{change(it.take(14))},label={Text(label)},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),modifier=Modifier.fillMaxWidth(),singleLine=true)
                }
                val estimate=remember(distance,efficiency,price){
                    runCatching{ReferenceEstimates.trip(requireNotNull(ReferenceEstimates.number(distance)),requireNotNull(ReferenceEstimates.number(efficiency)),requireNotNull(ReferenceEstimates.number(price)))}.getOrNull()
                }
                if(estimate!=null){
                    FinAmount(money(estimate.costMinor,"INR"),MaterialTheme.typography.headlineMedium,lime)
                    Text("${estimate.litres.toPlainString()} L estimated · ${money(estimate.costPerKmMinor,"INR")}/km",color=cyan)
                }else if(listOf(distance,efficiency,price).all{it.isNotBlank()})Text("Check distance, efficiency and price.",color=warm)
                Text("Planning only. Actual fuel consumption and recorded expenses remain separate.",color=muted,style=MaterialTheme.typography.bodySmall)
            }
        }
    }
}

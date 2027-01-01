package com.lumafin.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import android.content.res.Configuration
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Picker epochs are UTC civil dates; the editor converts the chosen local
 * date/time into its payment epoch only when the user commits the transaction. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun PaymentDateTimeFields(date:String,clock:String,onDate:(String)->Unit,onTime:(String)->Unit) {
    val day=LocalDate.parse(date)
    val time=LocalTime.parse(clock)
    var showDate by remember { mutableStateOf(false) }
    var showTime by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        OutlinedButton(onClick={showDate=true},modifier=Modifier.weight(1.2f).heightIn(min=52.dp)){
            Column{Text("Date",style=MaterialTheme.typography.labelMedium);Text(day.format(DateTimeFormatter.ofPattern("d MMM yyyy")))}
        }
        OutlinedButton(onClick={showTime=true},modifier=Modifier.weight(1f).heightIn(min=52.dp)){
            Column{Text("Time",style=MaterialTheme.typography.labelMedium);Text(time.format(DateTimeFormatter.ofPattern("HH:mm:ss")))}
        }
    }
    if(showDate){
        val picker=rememberDatePickerState(initialSelectedDateMillis=day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(onDismissRequest={showDate=false},
            confirmButton={TextButton(enabled=picker.selectedDateMillis!=null,onClick={
                picker.selectedDateMillis?.let{onDate(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString())}
                showDate=false
            }){Text("Apply")}},
            dismissButton={TextButton(onClick={showDate=false}){Text("Cancel")}}){
            DatePicker(state=picker,showModeToggle=true)
        }
    }
    if(showTime){
        val picker=rememberTimePickerState(initialHour=time.hour,initialMinute=time.minute,is24Hour=true)
        AlertDialog(onDismissRequest={showTime=false},title={Text("Payment time")},text={
            if(LocalConfiguration.current.orientation==Configuration.ORIENTATION_LANDSCAPE||LocalDensity.current.fontScale>1.3f)
                TimeInput(state=picker)
            else TimePicker(state=picker)
        },confirmButton={TextButton(onClick={
            val chosen=if(picker.hour==time.hour&&picker.minute==time.minute)time else LocalTime.of(picker.hour,picker.minute)
            onTime(chosen.format(DateTimeFormatter.ofPattern("HH:mm:ss")));showTime=false
        }){Text("Apply")}},dismissButton={TextButton(onClick={showTime=false}){Text("Cancel")}})
    }
}

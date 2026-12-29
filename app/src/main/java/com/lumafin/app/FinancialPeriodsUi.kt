package com.lumafin.app

import android.app.DatePickerDialog
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.lumafin.app.ledger.DateRange
import com.lumafin.app.ledger.Period
import com.lumafin.app.ledger.ReportPeriods
import com.lumafin.app.ledger.RecurringCycle
import java.time.LocalDate
import java.time.format.DateTimeFormatter

internal object FinancialPreferences {
    private fun prefs(context:Context)=context.getSharedPreferences("reporting",Context.MODE_PRIVATE)
    fun salaryDay(context:Context)=prefs(context).getInt("salary_day",7).coerceIn(1,31)
    fun setSalaryDay(context:Context,day:Int){prefs(context).edit().putInt("salary_day",day.coerceIn(1,31)).apply()}
    fun defaultPeriod(context:Context)=if(prefs(context).getBoolean("salary_default",false))Period.SALARY else Period.THIS_MONTH
    fun setSalaryDefault(context:Context,enabled:Boolean){prefs(context).edit().putBoolean("salary_default",enabled).apply()}
    fun recurringCycle(context:Context)=RecurringCycle(if(defaultPeriod(context)==Period.SALARY)salaryDay(context) else null)
}
private val fullDate=DateTimeFormatter.ofPattern("d MMM yyyy")
internal fun DateRange.displayRange()= "${start.format(fullDate)} – ${end.format(fullDate)}"

@Composable internal fun DateRangeFields(range:DateRange,change:(DateRange)->Unit){
    val context=LocalContext.current
    fun pick(initial:LocalDate,chosen:(LocalDate)->Unit){
        DatePickerDialog(context,{_,y,m,d->chosen(LocalDate.of(y,m+1,d))},initial.year,initial.monthValue-1,initial.dayOfMonth).show()
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        OutlinedButton(onClick={pick(range.start){change(DateRange(it,maxOf(it,range.end)))}},modifier=Modifier.weight(1f)){Text("From\n${range.start.format(fullDate)}")}
        OutlinedButton(onClick={pick(range.end){change(DateRange(minOf(it,range.start),it))}},modifier=Modifier.weight(1f)){Text("Through\n${range.end.format(fullDate)}")}
    }
}

@Composable internal fun ReportPeriodControls(period:Period,custom:DateRange,salaryDay:Int,change:(Period)->Unit,changeRange:(DateRange)->Unit){
    Choice("Reporting period",Period.entries,period,{it.label},change)
    if(period==Period.CUSTOM)DateRangeFields(custom,changeRange)
    else ReportPeriods.range(period,LocalDate.now(),salaryDay)?.let{Text(it.displayRange(),color=muted,style=MaterialTheme.typography.labelMedium)}
}
@Composable internal fun SalarySettings(activity:MainActivity){
    var day by remember {mutableIntStateOf(activity.salaryDay)}
    var defaultSalary by remember{mutableStateOf(FinancialPreferences.defaultPeriod(activity)==Period.SALARY)}
    Choice("Salary day",(1..31).toList(),day,{"Day $it"}){day=it;activity.configureSalaryDay(it)}
    Text("Current cycle: "+ReportPeriods.salary(LocalDate.now(),day).displayRange(),color=muted)
    Text("If a month is shorter than your chosen day, its last day is used. Edit the custom report dates if salary arrives earlier or later.",color=muted,style=MaterialTheme.typography.bodySmall)
    Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
        Text("Use salary cycle for default reports and recurring budgets",Modifier.weight(1f))
        Switch(defaultSalary,{defaultSalary=it;FinancialPreferences.setSalaryDefault(activity,it);activity.reportDefault=FinancialPreferences.defaultPeriod(activity)})
    }
    Text("The same recurring cycle governs budget alerts and forecasts. Changing this setting reuses your saved limits; no transactions are edited.",color=muted,style=MaterialTheme.typography.bodySmall)
}

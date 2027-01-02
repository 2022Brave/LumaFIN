package com.lumafin.app

import android.content.Context

internal enum class DashboardWidget(val label:String){
    METRICS("Income & movement"), FINANCE("Accounts & bills"), RECENT("Recent activity"),
    FLOW("Money activity"), BUDGET("Current-cycle budgets")
}

/** UI-only preference: changing cards cannot mutate the ledger or reporting period. */
internal data class DashboardLayout(val order:List<DashboardWidget>,val hidden:Set<DashboardWidget>){
    val visible get()=order.filterNot{it in hidden}
    fun move(widget:DashboardWidget,delta:Int):DashboardLayout{
        val from=order.indexOf(widget)
        val to=(from+delta).coerceIn(0,order.lastIndex)
        if(from<0||from==to)return this
        return copy(order=order.toMutableList().apply{add(to,removeAt(from))})
    }
    fun toggle(widget:DashboardWidget)=copy(hidden=if(widget in hidden)hidden-widget else hidden+widget)
    companion object{
        val defaults=DashboardLayout(listOf(DashboardWidget.RECENT,DashboardWidget.METRICS,DashboardWidget.FINANCE,DashboardWidget.FLOW,DashboardWidget.BUDGET),setOf(DashboardWidget.FLOW,DashboardWidget.BUDGET))
        fun decode(order:String?,hidden:String?):DashboardLayout{
            fun parse(raw:String?)=raw.orEmpty().split(",").mapNotNull{token->DashboardWidget.entries.firstOrNull{it.name==token}}
            return DashboardLayout((parse(order)+defaults.order).distinct(),
                if(hidden==null) defaults.hidden else parse(hidden).toSet())
        }
    }
}
internal object DashboardPreferences{
    private fun prefs(context:Context)=context.getSharedPreferences("dashboard_layout",Context.MODE_PRIVATE)
    fun load(context:Context)=DashboardLayout.decode(prefs(context).getString("order",null),prefs(context).getString("hidden",null))
    fun save(context:Context,layout:DashboardLayout){
        prefs(context).edit().putString("order",layout.order.joinToString(","){it.name})
            .putString("hidden",layout.hidden.joinToString(","){it.name}).apply()
    }
}

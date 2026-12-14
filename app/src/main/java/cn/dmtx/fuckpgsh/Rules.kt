package cn.dmtx.fuckpgsh

enum class SyncAction { WAIT, SETTLE, VERIFY }
data class Payment(val label:String,val amount:String)

object Rules {
    private val phoneNumber=Regex("1[0-9]{10}")
    internal fun maskPhone(phone:String):String? =
        phone.takeIf(phoneNumber::matches)?.let { it.take(3)+"***"+it.takeLast(4) }

    // The recent-device filter "5" is distinct from the detail category.
    // Network shower controllers report "08"; retain support for "04".
    fun deviceProblem(category:String, bluetooth:String, payment:String):String? = when {
        category.isBlank() -> "平台未返回设备类型，请在胖乖生活核实"
        category !in setOf("04", "08") -> "该设备类型暂不支持洗浴"
        bluetooth in setOf("1","true") -> "该设备需要蓝牙，请使用胖乖生活"
        bluetooth !in setOf("","0","false") -> "无法确定设备连接方式，请在胖乖生活核实"
        payment !in setOf("","after") -> "当前仅支持先用后付，请在胖乖生活核实付款方式"
        else -> null
    }

    fun sync(status:String,remote:String,expected:String):SyncAction {
        if(expected.isBlank() || (remote.isNotBlank() && remote!=expected))return SyncAction.VERIFY
        if(status=="2")return SyncAction.WAIT
        if(status in listOf("0","1") && remote==expected)return SyncAction.SETTLE
        return SyncAction.VERIFY
    }

    fun matches(id:String,no:String,seenId:String,seenNo:String):Boolean {
        if(id.isNotEmpty() && seenId.isNotEmpty() && id!=seenId)return false
        if(no.isNotEmpty() && seenNo.isNotEmpty() && no!=seenNo)return false
        return (id.isNotEmpty() && id==seenId) || (no.isNotEmpty() && no==seenNo)
    }

    // The only amount used for a receipt is the top-level payment amount.
    // Device estimates, list prices and discounts cannot prove a debit.
    fun payment(status:String,paid:Boolean?,amount:String,payPrice:String="",
                hasPaymentRecord:Boolean=false):Payment {
        val confirmed=paid==true || hasPaymentRecord
        val label=when {
            status in setOf("4","5") -> "退款状态待核实"
            (status=="0" || paid==false) && confirmed -> "支付待核实"
            status=="0" || paid==false -> "未支付"
            status=="1" -> "订单已关闭"
            confirmed && status in setOf("","2","3") -> "已支付"
            status=="3" -> "已完成 · 支付待核实"
            else -> "支付待核实"
        }
        val yuan=when {
            payPrice.matches(Regex("[0-9]{1,8}([.][0-9]{1,2})?")) ->
                payPrice.toBigDecimal().setScale(2).toPlainString()
            amount.matches(Regex("[0-9]{1,8}[.][0-9]{2}")) -> amount
            else -> ""
        }
        return Payment(label,if(label=="已支付")yuan else "")
    }

    private val serverClock=java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss")
        .withResolverStyle(java.time.format.ResolverStyle.STRICT)
    fun timestamp(value:String):Long?=runCatching {
        java.time.LocalDateTime.parse(value,serverClock)
            .atZone(java.time.ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli()
    }.getOrNull()?.takeIf { it>0L }

    fun billedInterval(begin:String,end:String):Long? {
        val start=timestamp(begin) ?: return null
        val stopped=timestamp(end) ?: return null
        return (stopped-start).takeIf { it in 1..86_400_000L }
    }

    fun elapsed(startWall:Long,startTicks:Long,nowWall:Long,nowTicks:Long):Long {
        val wall=(nowWall-startWall).coerceAtLeast(0)
        if(startTicks<=0 || nowTicks<startTicks) return wall
        return nowTicks-startTicks
    }
    fun clock(durationMs:Long):String {
        val s=durationMs.coerceAtLeast(0)/1000
        return if(s<3600) String.format(java.util.Locale.ROOT,"%02d:%02d",s/60,s%60)
        else String.format(java.util.Locale.ROOT,"%02d:%02d:%02d",s/3600,s/60%60,s%60)
    }

    fun endedZero(work:String,amount:String,expected:String,remote:String):Boolean =
        expected.isNotBlank() && expected==remote && work in setOf("0","1") &&
            amount.toBigDecimalOrNull()?.signum()==0

    fun lookup(ended:Boolean,zero:Boolean,missing:Boolean,tries:Int):Lookup {
        if(tries<3) return Lookup.RETRY
        if(!ended) return Lookup.VERIFY
        return if(zero && missing) Lookup.NO_BILL else Lookup.DEFER
    }
}
enum class Lookup { RETRY, NO_BILL, DEFER, VERIFY }

package cn.dmtx.fuckpgsh

// Only local descriptions and short numeric status codes reach the UI.
// Server messages may contain account, device or order identifiers.
class Notice(val reason:String, val expired:Boolean=false) : Exception(reason)
class NoDetail : Exception()

object PlatformError {
    private val stages=mapOf(
        "common/sms/sendCode" to "发送验证码",
        "user/reg" to "登录",
        "goods/latestUsed" to "同步最近设备",
        "goods/scan/v2" to "识别设备码",
        "goods/normal/skus" to "查询计费规格",
        "goods/normal/details" to "读取设备信息",
        "userIntegral/checkUserIsRisk" to "核对账号",
        "payChannelRoute/addUserAfterPayChannel" to "核对后付渠道",
        "orderRisk/isCheckLocation" to "核对位置要求",
        "goods/water/unlock" to "启动设备",
        "goods/water/sync" to "同步设备状态",
        "order/afterPay/creating" to "生成账单",
        "order/detail" to "查询账单"
    )
    private val loginMarkers=listOf("未登录","未登陆","重新登录","重新登陆","登录已过期",
        "登录过期","登录失效","登录已失效","登录状态失效","登录状态已失效","登录超时",
        "登录信息失效","登录信息已失效","登录凭证已过期","token失效","token过期",
        "token已过期","token无效","tokenexpired","invalidtoken","notloggedin")

    fun check(path:String,authenticated:Boolean,http:Int,code:String="",message:String="") {
        val accepted=http in 200..299
        if(accepted && code in setOf("0","200"))return
        val stage=stages[path] ?: "平台请求"
        val number=when {
            !accepted -> "HTTP $http"
            code.matches(Regex("-?[0-9]{1,7}")) -> "错误码 $code"
            else -> "未返回有效错误码"
        }
        val hint=message.lowercase().filterNot { it.isWhitespace() }
        fun reject(reason:String,expired:Boolean=false):Nothing =
            throw Notice("${stage}失败（$number）\n$reason",expired)
        when {
            http==429 || code=="429" || "频繁" in hint -> reject("操作过于频繁，请稍后再试。")
            http>=500 -> reject("平台服务暂时不可用，请稍后再查。")
            code=="2128" || "有未支付订单" in hint -> reject("有未支付订单，请先在胖乖生活处理。")
            authenticated && (http==401 || code=="401" || loginMarkers.any { it in hint }) ->
                reject("登录已失效，请使用原账号重新登录。",true)
            !accepted -> reject("平台未接受请求，请在胖乖生活核实。")
            path=="order/detail" && code=="100000" -> throw NoDetail()
            !authenticated -> reject("请核对手机号和验证码，或稍后再试。")
            "二维码" in hint && listOf("过期","无效","失效").any { it in hint } ->
                reject("设备码已失效，请重新扫描机器屏幕上的二维码。")
            "设备离线" in hint || "设备不在线" in hint -> reject("设备离线，请在机器上确认联网状态。")
            "使用中" in hint || "占用" in hint -> reject("设备可能正在使用，请在现场确认。")
            else -> reject("平台未接受请求，请在胖乖生活核实。")
        }
    }
}

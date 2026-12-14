package cn.dmtx.fuckpgsh

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection

fun JSONObject.field(k:String) = if(isNull(k)) "" else get(k).toString().trim()
fun JSONObject.need(k:String) = field(k).ifEmpty { throw Notice("平台缺少必要信息，请在胖乖生活核对") }
fun JSONArray.objects() = List(length()) { getJSONObject(it) }

class Vault(ctx:Context) {
    private val prefs=ctx.getSharedPreferences("private",Context.MODE_PRIVATE)
    private fun key():SecretKey {
        val alias="cn.dmtx.fuckpgsh.v1"
        val ks=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return ks.getKey(alias,null) as? SecretKey ?: KeyGenerator.getInstance("AES","AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build())
            generateKey()
        }
    }
    fun load():JSONObject {
        val value=prefs.getString("state",null) ?: return JSONObject()
        val bytes=Base64.decode(value,Base64.NO_WRAP)
        val c=Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,bytes,0,12))
        return JSONObject(String(c.doFinal(bytes,12,bytes.size-12),Charsets.UTF_8))
    }
    fun save(state:JSONObject){
        val c=Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE,key())
        val data=c.iv+c.doFinal(state.toString().toByteArray())
        if(!prefs.edit().putString("state",Base64.encodeToString(data,Base64.NO_WRAP)).commit())
            throw Notice("本地保存失败，请先在胖乖生活核对订单")
    }
}

data class Device(val id:String,val name:String,val site:String="") {
    fun json()=JSONObject().put("id",id).put("name",name).put("site",site)
    companion object {
        fun from(o:JSONObject)=Device(o.need("id"),o.need("name"),o.field("site"))
    }
}
data class Ready(val device:Device,val sku:String,val imei:String)

class Platform(private val token:String="") {
    private fun enc(s:String)=URLEncoder.encode(s,"UTF-8")
    private fun post(path:String,vararg params:Pair<String,String>):Any {
        val form=params.toMutableList()
        if(token.isNotEmpty()) form.add("token" to token)
        val data=form.joinToString("&"){enc(it.first)+"="+enc(it.second)}.toByteArray()
        val con=URL("https://userapi.qiekj.com/"+path).openConnection() as HttpsURLConnection
        try {
            con.connectTimeout=10000; con.readTimeout=12000
            con.instanceFollowRedirects=false
            con.doOutput=true;con.useCaches=false;con.requestMethod="POST"
            con.setFixedLengthStreamingMode(data.size)
            con.setRequestProperty("Content-Type","application/x-www-form-urlencoded;charset=UTF-8")
            con.setRequestProperty("timestamp",System.currentTimeMillis().toString())
            con.setRequestProperty("Version","1.59.3")
            con.setRequestProperty("channel",if(token.isEmpty()) "android_app" else "channel")
            con.setRequestProperty("phoneBrand",android.os.Build.BRAND)
            if(token.isNotEmpty()) {
                con.setRequestProperty("token",token);con.setRequestProperty("Authorization",token)
            }
            con.outputStream.use { it.write(data) }
            val http=con.responseCode
            if(http !in 200..299)PlatformError.check(path,token.isNotEmpty(),http)
            val result=JSONObject(con.inputStream.bufferedReader().use { it.readText() })
            val code=result.field("code")
            val messages=listOf(result.field("msg"),result.field("message")).filter { it.isNotBlank() }
            if(code !in setOf("0","200") && PlatformError.emptyHistoryResponse(path,http,code,messages))return JSONArray()
            PlatformError.check(path,token.isNotEmpty(),http,code,messages.joinToString(" "))
            return result.opt("data") ?: JSONObject.NULL
        } finally { con.disconnect() }
    }
    fun sms(phone:String){ post("common/sms/sendCode","phone" to phone,"template" to "reg") }
    fun login(phone:String,code:String)=(post("user/reg","channel" to "android_app","phone" to phone,"verify" to code) as JSONObject).need("token")
    fun recent()=parseRecentDevices(post("goods/latestUsed","categoryCode" to "5"))
    fun scan(sn:String):Device {
        val info=post("goods/scan/v2","SN" to sn) as JSONObject
        if(info.field("jumpToAlipayFlag2") in listOf("1","true")) throw Notice("请使用支付宝扫描该设备")
        return Device(info.need("id"),info.field("goodsName"),info.field("shopName"))
    }
    fun inspect(d:Device):Ready {
        val list=post("goods/normal/skus","goodsId" to d.id) as JSONArray
        val sku=list.objects().singleOrNull() ?: throw Notice("没有唯一计费规格，请在胖乖生活选择")
        if(sku.field("scanAvailable") in listOf("false","0")) throw Notice("设备暂不可用")
        val o=post("goods/normal/details","goodsId" to d.id) as JSONObject
        if(o.field("goodsId").let { it.isNotEmpty() && it!=d.id }) throw Notice("设备编号不一致")
        val category=o.field("categoryCode")
        Rules.deviceProblem(category,o.field("isBluetooth"),o.field("payment"))?.let { throw Notice(it) }
        val name=o.field("name").ifEmpty { o.field("goodsName") }.ifEmpty { d.name }
        if(name.isBlank()) throw Notice("无法核对设备名称")
        return Ready(Device(d.id,name,o.field("shopName").ifEmpty { d.site }),sku.need("skuId"),o.need("imei"))
    }
    fun prepare(r:Ready){
        val risk=post("userIntegral/checkUserIsRisk")
        if(risk==true || (risk as? JSONObject)?.optBoolean("risk")==true) throw Notice("请先在官方应用核对账号")
        post("payChannelRoute/addUserAfterPayChannel","method" to "15")
        // Water location-check parameter used by qiekj-android. It is not a details filter.
        val location=post("orderRisk/isCheckLocation","categoryCode" to "04","imei" to r.imei)
        if(location!=JSONObject.NULL && location!=false && location.toString() !in listOf("","0","false","{}")) {
            throw Notice("无法确认位置校验结果，请在胖乖生活操作")
        }
    }
    fun unlock(sku:String)=(post("goods/water/unlock","skuId" to sku,"promotions" to "[]") as JSONObject).need("orderNo")
    fun sync(sku:String)=post("goods/water/sync","skuId" to sku) as JSONObject
    fun after(no:String)=(post("order/afterPay/creating","orderNo" to no) as JSONObject).need("orderId")
    fun detail(order:JSONObject):JSONObject {
        val id=order.field("orderId")
        val no=order.need("orderNo")
        val info=post("order/detail",if(id.isEmpty()) "orderNo" to no else "orderId" to id) as? JSONObject
            ?: throw NoDetail()
        if(info.length()==0)throw NoDetail()
        val returned=info.field("id").ifBlank { info.field("orderId") }
        if(!Rules.matches(id,no,returned,info.field("orderNo"))) throw Notice("订单信息未匹配，请在胖乖生活核对")
        val payTime=Rules.timestamp(info.field("payTime"))
        val start=Rules.timestamp(info.field("beginTime"))
        val hasRecord=payTime!=null && (start==null || payTime>=start) &&
            (info.field("payTypeName").isNotBlank() || info.field("payType").isNotBlank())
        val payment=Rules.payment(info.field("orderStatus"),info.opt("paid") as? Boolean,
            info.field("actualPayAmount"),info.field("payPrice"),hasRecord)
        val next=JSONObject(order.toString()).put("status",payment.label).put("amount",payment.amount)
        if(returned.isNotBlank())next.put("orderId",returned)
        val duration=Rules.billedInterval(info.field("beginTime"),info.field("finishTime"))
        if(duration!=null) {
            next.put("durationMs",duration).put("fromServer",true)
        }
        return next
    }
}

internal fun parseRecentDevices(data:Any):List<Device> {
    if(data===JSONObject.NULL || data=="" || (data is JSONObject && data.length()==0))return emptyList()
    val records=data as? JSONArray ?: throw Notice("同步最近设备失败，平台返回了无法识别的设备列表。")
    val devices=(0 until records.length()).mapNotNull { index ->
        val row=records.optJSONObject(index) ?: return@mapNotNull null
        val id=row.field("goodsId").ifBlank { row.field("id") }
        if(id.isBlank())return@mapNotNull null
        Device(id,row.field("goodsName").ifBlank { "淋浴设备" },row.field("shopName"))
    }
    if(devices.isEmpty() && records.length()>0){
        throw Notice("同步最近设备失败，平台返回的设备缺少编号。")
    }
    return devices.distinctBy { it.id }
}

package cn.dmtx.fuckpgsh

import org.junit.Assert.*
import org.junit.Test

class PlatformErrorTest {
    @Test fun agreementPromptRequiresAnExplicitPaymentResponse() {
        val path="payChannelRoute/addUserAfterPayChannel"
        val required=error("2","支付宝未签约",path=path)
        assertTrue(required.agreementRequired)
        assertFalse(required.expired)
        assertFalse(error("2","支付宝未签约").agreementRequired)
        assertFalse(error("2","请求暂时失败",path=path).agreementRequired)
        assertFalse(error("401","支付宝未签约",path=path).agreementRequired)
    }
    @Test fun explicitEmptyHistoryAppliesOnlyToRecentDevices() {
        val path="goods/latestUsed"
        val empty=listOf("暂无使用记录。")
        assertTrue(PlatformError.emptyHistoryResponse(path,200,"2",empty))
        assertFalse(PlatformError.emptyHistoryResponse(path,200,"401",empty))
        assertFalse(PlatformError.emptyHistoryResponse(path,503,"2",empty))
        assertFalse(PlatformError.emptyHistoryResponse(path,200,"2",empty+ "请重新登录"))
        assertFalse(PlatformError.emptyHistoryResponse(path,200,"2",listOf("暂无数据")))
        assertFalse(PlatformError.emptyHistoryResponse("goods/water/unlock",200,"2",empty))
    }

    private fun error(code:String,msg:String="",http:Int=200,loggedIn:Boolean=true,
                      path:String="goods/latestUsed")=assertThrows(Notice::class.java) {
        PlatformError.check(path,loggedIn,http,code,msg)
    }

    @Test fun onlyClearConfirmedExpiredSessions() {
        assertTrue(error("401").expired)
        assertTrue(error("2","登录已失效，请重新登录").expired)
        assertFalse(error("2","请求暂时失败").expired)
        assertTrue(error("",http=401).expired)
        assertTrue(error("100000","登录状态已失效，请重新登录").expired)
        assertTrue(error("999","Token 已过期").expired)
        assertFalse(error("401","验证码错误",loggedIn=false).expired)
        assertFalse(error("100000").expired)
        assertFalse(error("2128","有未支付订单").expired)
    }

    @Test fun temporaryErrorsPreserveSession() {
        for (http in listOf(400,403,408,429,500,503))assertFalse(error("",http=http).expired)
        assertFalse(error("429","请求频繁").expired)
        assertFalse(error("500","设备离线").expired)
        assertFalse(error("123","二维码已过期").expired)
    }

    @Test fun receiptErrorIsNotProofOfNoCharge() {
        assertThrows(NoDetail::class.java) { PlatformError.check("order/detail",true,200,"100000") }
        assertTrue(error("100000","请重新登录",path="order/detail").expired)
        assertFalse(error("100000","订单异常",path="goods/water/unlock").expired)
    }

    @Test fun noSensitiveResponseInDisplayText() {
        val err=error("1234","privateServerContent",path="goods/normal/skus")
        assertTrue(err.reason.contains("查询计费规格"))
        assertTrue(err.reason.contains("1234"))
        assertFalse(err.reason.contains("privateServerContent"))
        assertFalse(error("phone=13800138000").reason.contains("13800138000"))
    }

    @Test fun successIsNotAnAuthFailure() {
        for(code in listOf("0","200")) PlatformError.check("goods/latestUsed",true,200,code,"请重新登录")
    }
}

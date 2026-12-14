package cn.dmtx.fuckpgsh

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.*
import org.junit.Test

class ClientTest {
    @Test fun masksOnlyValidPhoneNumbers() {
        assertEquals("130***0000",Rules.maskPhone("13000000000"))
        assertNull(Rules.maskPhone("1300000"))
        assertNull(Rules.maskPhone("1300000x000"))
    }

    @Test fun showerReceiptUsesPayPriceAndTimestamp() {
        assertEquals(Payment("已支付","1.20"),Rules.payment("2",null,"","1.20",true))
        assertEquals(Payment("已支付","0.50"),Rules.payment("2",null,"","0.5",true))
        assertEquals("",Rules.payment("2",null,"","1.20",false).amount)
        assertEquals("",Rules.payment("0",null,"","0.00",false).amount)
        assertEquals("",Rules.payment("0",null,"","1.20",true).amount)
        assertEquals("",Rules.payment("2",false,"","1.20",true).amount)
        assertEquals("",Rules.payment("5",null,"","1.20",true).amount)
    }
    @Test fun elapsedSurvivesPauseOrTimeChange() {
        assertEquals(62000L,Rules.elapsed(10000,100,5000,62100))
        assertEquals(15000L,Rules.elapsed(10000,5000,25000,3500))
        assertEquals("00:00",Rules.clock(-5))
        assertEquals("01:02",Rules.clock(62999))
        assertEquals("01:02:03",Rules.clock(3723000))
    }
    @Test fun serverEndCorrectsBackgroundDelay() {
        val begin="2026-12-12 23:59:59"
        assertEquals(62000L,Rules.billedInterval(begin,"2026-12-13 00:01:01"))
        assertNull(Rules.billedInterval(begin,begin))
        assertNull(Rules.billedInterval(begin,"--"))
        assertNull(Rules.billedInterval(begin,"2026-12-12 23:59:58"))
        assertNull(Rules.timestamp("2026-02-31 00:00:00"))
    }
    @Test fun zeroReadingAloneIsNotCompletion() {
        assertTrue(Rules.endedZero("1","0.00","ours","ours"))
        assertFalse(Rules.endedZero("2","0","ours","ours"))
        assertFalse(Rules.endedZero("1","0","ours","other"))
        assertFalse(Rules.endedZero("1","","ours","ours"))
        assertFalse(Rules.endedZero("1","0.01","ours","ours"))
        assertFalse(Rules.endedZero("1","0","",""))
    }
    @Test fun completedSessionCannotBlockHomeIndefinitely() {
        assertEquals(Lookup.RETRY,Rules.lookup(true,true,true,1))
        assertEquals(Lookup.RETRY,Rules.lookup(true,true,true,2))
        assertEquals(Lookup.NO_BILL,Rules.lookup(true,true,true,3))
        assertEquals(Lookup.DEFER,Rules.lookup(true,false,true,3))
        assertEquals(Lookup.DEFER,Rules.lookup(true,true,false,3))
        assertEquals(Lookup.VERIFY,Rules.lookup(false,true,true,3))
    }

    @Test fun acceptNetworkShowerAndLegacyWater() {
        assertNull(Rules.deviceProblem("08","0","after"))
        assertNull(Rules.deviceProblem("04","false","after"))
    }

    @Test fun keepDeviceChecksSeparate() {
        for (type in listOf("", "00", "01", "5", "09"))
            assertNotNull(Rules.deviceProblem(type,"0","after"))
        for (type in listOf("04", "08")) {
            for (flag in listOf("1", "true", "unknown"))
                assertNotNull(Rules.deviceProblem(type,flag,"after"))
            assertNotNull(Rules.deviceProblem(type,"0","before"))
            assertNotEquals(Rules.deviceProblem(type,"1","after"),Rules.deviceProblem(type,"0","before"))
        }
    }

    private val url="https://h5.qiekj.com/skip?SN=000000000000000"

    @Test fun cameraBufferWithPadding() {
        val m=QRCodeWriter().encode(url,BarcodeFormat.QR_CODE,400,400)
        val data=ByteArray(416*400){if(it%416<400 && m[it%416,it/416])0 else -1}
        assertEquals(url,Codes.read(data,400,400,416))
        assertEquals("000000000000000",Codes.serial(url))
    }

    @Test fun rejectUnknownCodes() {
        for (s in listOf(url+"0",url+"&SN=1",url+"#x",url.replace("https:","http:"),
            url.replace("com/","com.evil.invalid/"),url.replace("SN=","imei="),"not a QR URL")) assertNull(Codes.serial(s))
    }

    @Test fun rejectForeignOrder() {
        assertFalse(Rules.matches("A","B","X","B"))
        assertFalse(Rules.matches("A","B","A","X"))
        assertFalse(Rules.matches("A","B","",""))
        assertTrue(Rules.matches("A","B","A",""))
    }

    @Test fun unknownStatusesNeverSettle() {
        assertEquals(SyncAction.VERIFY,Rules.sync("1","other","current"))
        assertEquals(SyncAction.VERIFY,Rules.sync("","","current"))
        assertEquals(SyncAction.VERIFY,Rules.sync("0","","current"))
        assertEquals(SyncAction.VERIFY,Rules.sync("8","current","current"))
        assertEquals(SyncAction.WAIT,Rules.sync("2","","current"))
        assertEquals(SyncAction.SETTLE,Rules.sync("1","current","current"))
    }

    @Test fun unpaidZeroIsUnpaid() {
        assertEquals(Payment("未支付",""),Rules.payment("0",null,"0.00"))
        assertEquals(Payment("支付待核实",""),Rules.payment("0",true,"0.00"))
    }

    @Test fun requireEvidenceOfPayment() {
        assertEquals("",Rules.payment("3",null,"1.30").amount)
        assertEquals("",Rules.payment("3",true,"130").amount)
        assertEquals(Payment("已支付","1.30"),Rules.payment("3",true,"1.30"))
    }
}


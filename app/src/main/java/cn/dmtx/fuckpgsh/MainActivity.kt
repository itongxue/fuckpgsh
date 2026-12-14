package cn.dmtx.fuckpgsh

import android.app.*
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.text.InputType
import android.view.*
import android.widget.*
import org.json.*
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.Executors

private const val MATCH=-1
private const val WRAP=-2
private const val READ_TERMS=21
private val jobs=Executors.newSingleThreadExecutor()

class MainActivity:Activity(){
    private val ui=Handler(Looper.getMainLooper())
    private val vault by lazy { Vault(applicationContext) }
    private var state=JSONObject()
    private val token get()=state.field("session")
    private val maskedPhone get()=state.field("maskedPhone")
    private val expired get()=state.has("reauth")
    private val needsAlipaySetup get()=state.optBoolean("needsAlipaySetup")
    private var promptLogin=false
    private var recentError=""
    private var checkingAccount=false
    private val api get()=Platform(token)
    private val pending get()=state.optJSONObject("pending")
    private val recents get()=state.optJSONArray("recent")?.objects()?.map { Device.from(it) }.orEmpty()
    private val orders get()=state.optJSONArray("orders")?.objects().orEmpty()
    private val favorites get()=state.optJSONObject("favorites") ?: JSONObject()
    private lateinit var root:FrameLayout
    private lateinit var surface:FrameLayout
    private lateinit var dialogShade:View
    private lateinit var pages:GlassScene
    private lateinit var navigation:LiquidTabs
    private lateinit var content:LinearLayout
    private var busy=false
    private var frozen=false
    private var tab=0
    private var dialog:Dialog?=null
    private var active=false
    private var lastSMS=0L
    private var queued:String?=null
    private val poll=Runnable {
        if(active && pending!=null && !frozen){
            if(busy || dialog?.isShowing==true) schedule() else recover()
        }
    }
    private var clockText:TextView?=null
    private val tick=object:Runnable {
        override fun run(){
            val o=pending ?: return
            val display=clockText ?: return
            if(!active || o.field("phase")!="running")return
            val elapsed=elapsed(o)
            display.text=Rules.clock(elapsed)
            ui.postDelayed(this,1000L-elapsed%1000L)
        }
    }
    private fun elapsed(o:JSONObject)=Rules.elapsed(o.optLong("time"),o.optLong("ticks"),
        System.currentTimeMillis(),SystemClock.elapsedRealtime())
    private var checkedHistory=false
    private var updateStatus:TextView?=null
    private var checking=false
    private var updateDialog:Dialog?=null
    private var lastCheck:Long?=null
    private var available:Release?=null
    private val tabs=listOf("主页","订单","我的")
    private fun tip(msg:String)=Toast.makeText(this,msg,Toast.LENGTH_LONG).show()
    private fun save(key:String,value:Any?){
        val next=JSONObject(state.toString()).put(key,value)
        vault.save(next)
        state=next
    }
    override fun onCreate(s:Bundle?){
        super.onCreate(s)
        if(!TermsConsent.accepted(this)){
            if(s?.getBoolean("awaitingTerms")!=true){
                startActivityForResult(Intent(this,TermsActivity::class.java),READ_TERMS)
            }
            return
        }
        initializeMain(s)
    }
    private fun initializeMain(s:Bundle?){
        window.setDecorFitsSystemWindows(false)
        root=FrameLayout(this)
        root.setBackgroundColor(pageColor)
        surface=FrameLayout(this)
        root.addView(surface)
        dialogShade=View(this).apply {
            setBackgroundColor(0x47000000)
            visibility=View.GONE
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        root.addView(dialogShade,FrameLayout.LayoutParams(MATCH,MATCH))
        setContentView(root)
        root.setOnApplyWindowInsetsListener { _,ins ->
            val b=ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            surface.setPadding(b.left,b.top,b.right,b.bottom)
            ins
        }
        tab=s?.getInt("tab") ?: 0
        pages=GlassScene(this)
        pages.addOnLayoutChangeListener { view,_,_,_,_,_,_,_,_ ->
            val inset=((view.width-dp(540))/2).coerceAtLeast(0)
            view.setPadding(inset,0,inset,0)
        }
        surface.addView(pages)
        navigation=createNavigation()

        try { state=vault.load() } catch(_:Exception) { frozen=true }
        render()
        promptLogin=expired
        if(!frozen && token.isNotEmpty() && pending==null && s==null) checkSavedSession()
    }
    override fun onSaveInstanceState(out:Bundle) {
        out.putInt("tab",tab)
        out.putBoolean("awaitingTerms",!::root.isInitialized)
        super.onSaveInstanceState(out)
    }
    override fun onResume(){
        super.onResume()
        if(!::root.isInitialized)return
        active=true
        if(!busy && !frozen) {
            runCatching { state=vault.load() }.onFailure { frozen=true }
            render()
            if(promptLogin && expired && !frozen)login()
            schedule()
            if(pending==null) updateHistory()
        }
    }
    override fun onPause(){ active=false;ui.removeCallbacks(poll);ui.removeCallbacks(tick);super.onPause() }
    override fun onDestroy(){ dialog?.dismiss();ui.removeCallbacks(poll);ui.removeCallbacks(tick);super.onDestroy() }
    private fun schedule(delay:Long=3000){
        ui.removeCallbacks(poll)
        if(active && token.isNotEmpty() && pending?.field("phase") in setOf("running","settling","detail","lookup","unknown"))
            ui.postDelayed(poll,delay)
    }
    private fun expireSession(error:Notice,previous:String) {
        if(previous.isBlank() || token!=previous || isDestroyed || isFinishing)return
        if(vault.load().field("session")!=previous)return
        val next=JSONObject(state.toString()).put("reauth",error.reason)
        next.remove("session")
        vault.save(next)
        state=next
        queued=null
        recentError=""
        checkedHistory=false
        ui.removeCallbacks(poll)
        close()
        render()
        promptLogin=true
        if(active)login()
    }

    // A failed read-only startup check must not clear a valid session or the cache.
    private fun checkSavedSession(){
        val previous=token
        checkingAccount=true
        jobs.execute {
            val result=runCatching { Platform(previous).recent() }
            ui.post {
                checkingAccount=false
                if(isDestroyed || isFinishing || frozen || previous!=token || pending!=null || busy)return@post
                try {
                    val error=result.exceptionOrNull()
                    if(error is Notice && error.expired){
                        expireSession(error,previous)
                        return@post
                    }
                    result.fold({list ->
                        save("recent",JSONArray(list.map{it.json()}))
                        recentError=""
                    },{ recentError=recentFailure(it) })
                    if(tab==0)render()
                    if(active && error==null)updateHistory()
                } catch(_:Exception) { frozen=true;render() }
            }
        }
    }

    private fun <T> task(label:String,work:()->T,failed:((Throwable)->Unit)?=null,done:(T)->Unit){
        if(busy || frozen)return
        val previous=token
        busy=true
        if(label.isNotBlank()) {
            requestedOrientation=android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LOCKED
            render(label)
        }
        jobs.execute {
            val result=runCatching(work)
            ui.post {
                busy=false
                if(isDestroyed||isFinishing)return@post
                try {
                    result.fold({done(it)},{
                        if(it is Notice && it.expired && previous.isNotEmpty()){
                            expireSession(it,previous)
                            return@fold
                        }
                        if(it is Notice && it.agreementRequired && previous.isNotEmpty() && token==previous){
                            save("needsAlipaySetup",true)
                            render()
                            if(active)signingHelp(it.reason)
                            return@fold
                        }
                        if(failed!=null){ failed(it);return@fold }
                        render()
                        val msg=(it as? Notice)?.reason ?: if(pending!=null) "订单状态待核实，请勿重复启动" else "请求失败，请检查网络或使用胖乖生活核实"
                        if(active && label.isNotBlank() && it is Notice){
                            val caution=if(pending!=null)"\n请先在设备和胖乖生活核实，切勿重复启动。" else ""
                            sheet("操作未完成",msg+caution){
                                button("知道了"){close()}
                                button("反馈问题",primary=false){feedback()}
                            }
                        }else tip(msg)
                    })
                } catch(_:Exception) {
                    frozen=true;render()
                } finally {
                    if(!busy) requestedOrientation=android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            }
        }
    }
    private fun rounded(vararg colors:Int,r:Int=26)=GradientDrawable(GradientDrawable.Orientation.TL_BR,colors).apply {cornerRadius=dp(r).toFloat()}
    private fun LinearLayout.place(v:View,w:Int=MATCH,h:Int=WRAP,top:Int=0,weight:Float=0f){
        addView(v,LinearLayout.LayoutParams(if(w>0)dp(w) else w,if(h>0)dp(h) else h,weight).apply{topMargin=dp(top)})
    }
    private fun box(row:Boolean=false)=LinearLayout(this).apply{
        orientation=if(row)LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        gravity=Gravity.CENTER_VERTICAL or Gravity.CENTER_HORIZONTAL
    }
    private fun text(s:String,sz:Int=15,bold:Boolean=false,col:Int=ink,center:Boolean=false)=TextView(this).apply{
        text=s;textSize=sz.toFloat();setTextColor(col)
        typeface=Typeface.create(Typeface.DEFAULT,if(bold) 700 else 450,false)
        gravity=if(center)Gravity.CENTER else Gravity.CENTER_VERTICAL
        includeFontPadding=false
        setLineSpacing(0f,1.08f)
    }
    private fun View.touch(action:()->Unit){
        isFocusable=true
        setOnClickListener { if(!busy && !frozen) { try { action() } catch(_:Exception) { close();frozen=true;render() } } }
        setOnTouchListener { v,e ->
            when(e.actionMasked){
                MotionEvent.ACTION_DOWN -> v.animate().scaleX(.963f).scaleY(.963f).setDuration(100).start()
                MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(170).start()
            }
            false
        }
    }
    private fun LinearLayout.button(s:String,icon:String="",primary:Boolean=true,top:Int=12,action:()->Unit){
        val color=if(primary)Color.WHITE else blue
        val b=box(true)
        b.background=if(primary) rounded(0xff159eff.toInt(),0xff075ff5.toInt(),0xff254ce8.toInt(),r=34).apply {
            setStroke(dp(1),0x93ffffff.toInt())
        } else Lens(b)
        if(primary){b.elevation=dp(7).toFloat();b.outlineSpotShadowColor=0xff196cf6.toInt()}
        if(icon.isNotEmpty()){
            b.place(Glyph(this@MainActivity,icon,color),23,23)
            b.place(View(this@MainActivity),10,1)
        }
        b.place(text(s,if(primary)18 else 16,true,color,true),WRAP)
        b.touch(action)
        place(b,h=if(primary)60 else 54,top=top)
    }
    private fun card(top:Int=12,body:LinearLayout.()->Unit) {
        val v=box()
        v.background=rounded(Color.WHITE,Color.WHITE,r=16)
        v.setPadding(dp(17),dp(5),dp(15),dp(5))
        v.body()
        content.place(v,top=top)
    }
    private fun section(title:String,action:String="",click:()->Unit={}){
        val b=box(true)
        b.setPadding(dp(5),0,0,0)
        b.place(text(title,15,false,muted).apply { isAccessibilityHeading=true },0,WRAP,0,1f)
        if(action.isNotEmpty()){
            val refresh=box()
            refresh.contentDescription=action
            refresh.place(Glyph(this,"刷新",ink),21,21)
            refresh.touch(click)
            b.place(refresh,48,48)
        }
        content.place(b,h=48,top=6)
    }
    private fun LinearLayout.line(s:String,small:String,kind:String,end:String="",click:(()->Unit)?=null):TextView{
        val row=box(true)
        row.minimumHeight=dp(66)
        row.setPadding(0,dp(9),0,dp(9))
        row.place(Glyph(this@MainActivity,kind,ink),23,23)
        val words=box()
        words.setPadding(dp(15),0,dp(8),0)
        words.place(text(s,17).apply { typeface=Typeface.create(Typeface.DEFAULT,530,false) })
        val subtitle=text(small,13,false,muted)
        if(small.isNotEmpty()) words.place(subtitle,top=3)
        row.place(words,0,WRAP,0,1f)
        if(end.isNotEmpty())row.place(text(end,14,false,muted).apply {maxWidth=dp(106)},WRAP)
        if(click!=null){
            row.place(Glyph(this@MainActivity,"更多",0xffa2a3a6.toInt()),18,18)
            row.touch(click)
        }
        place(row)
        return subtitle
    }

    private fun render(loading:String=""){
        if(isDestroyed)return
        updateStatus=null
        ui.removeCallbacks(tick)
        clockText=null
        pages.removeAllViews()
        val shell=FrameLayout(this).apply {clipChildren=false}
        pages.addView(shell,FrameLayout.LayoutParams(MATCH,MATCH,Gravity.CENTER))
        val scroll=ScrollView(this).apply{isVerticalScrollBarEnabled=false;clipToPadding=false}
        content=box().apply {clipChildren=false;clipToPadding=false}
        content.setPadding(dp(12),dp(4),dp(12),dp(106))
        scroll.addView(content,FrameLayout.LayoutParams(MATCH,WRAP))
        shell.addView(scroll)
        val title=when(tab){0->getString(R.string.app_name);1->"洗浴订单";else->"我的"}
        content.place(text(title,21,false,ink,true).apply { isAccessibilityHeading=true },h=62)
        if(frozen)card {place(text("本地数据暂时无法读取，请在胖乖生活核对订单后重启应用。"))}
        else if(loading.isNotBlank()){
            card(42){place(ProgressBar(this@MainActivity),38,38);place(text(loading,16,true,ink,true),top=16)}
        }else when(tab) {
            0 -> home()
            1 -> history()
            else -> account()
        }
        navigation.select(tab)
    }

    private fun createNavigation():LiquidTabs {
        val nav=LiquidTabs(this)
        nav.source=pages
        nav.onSelect={index ->
            if(!busy && !frozen && tab!=index)go(index)
        }
        tabs.forEachIndexed { i,label ->
            val item=box()
            item.place(Glyph(this,if(i==2)"个人" else label,ink),22,22)
            item.place(text(label,12,false,ink,true),top=2)
            nav.addTab(item)
        }
        surface.addView(nav,FrameLayout.LayoutParams(WRAP,dp(90),Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        return nav
    }

    private fun go(index:Int){
        tab=index
        render()
        if(index==1 && pending==null)updateHistory()
    }

    private fun statusCard(){
        val banner=FrameLayout(this).apply {
            background=rounded(0xffe5f9e9.toInt(),0xffd8f8dc.toInt(),0xffe2fae6.toInt(),r=16)
            clipToOutline=true
        }
        val width=resources.configuration.screenWidthDp
        val mark=if(width<360 || resources.configuration.fontScale>1.2f)96 else 144
        banner.addView(ShowerMark(this),FrameLayout.LayoutParams(dp(mark),dp(mark),
            Gravity.BOTTOM or Gravity.END).apply {rightMargin=-dp(8);bottomMargin=dp(5)})
        val fields=box().apply {
            gravity=Gravity.START
            setPadding(dp(17),dp(18),dp(mark-6),dp(21))
            clipChildren=false
            clipToPadding=false
        }
        val (title,hint)=when {
            expired -> "登录已失效" to "请重新登录后使用"
            needsAlipaySetup -> "待开通免密支付" to "在胖乖生活签约后重试"
            token.isEmpty() -> "未登录" to "扫码后可登录"
            checkingAccount -> "正在同步" to "正在核对登录状态"
            recentError.isNotEmpty() -> "已登录" to "最近设备暂未同步"
            else -> "已就绪" to "暂无进行中的订单"
        }
        fields.place(text(title,23,true))
        fields.place(text(hint,15,false,0xff415c49.toInt()),top=4)
        val scan=box(true).apply {
            glass(0x65e6ffea,9)
            minimumWidth=dp(168)
            minimumHeight=dp(53)
            setPadding(dp(14),dp(9),dp(14),dp(9))
            place(Glyph(this@MainActivity,when {
                expired->"我的"
                needsAlipaySetup->"声明"
                else->"扫码"
            },ink),23,23)
            place(View(this@MainActivity),9,1)
            val action=when {
                expired->"重新登录"
                needsAlipaySetup->"去签约"
                else->"扫码洗浴"
            }
            place(text(action,17,false,ink,true),WRAP)
            touch { if(expired)login() else scanner() }
        }
        fields.place(scan,WRAP,top=22)
        banner.addView(fields,FrameLayout.LayoutParams(MATCH,WRAP))
        content.place(banner,top=3)
    }

    private fun home(){
        pending?.let {pendingPanel(it);return}
        statusCard()
        if(expired)return
        val fav=favorites
        val recent=recents.sortedByDescending {fav.has(it.id)}
        section("最近使用",if(token.isEmpty()) "" else "刷新"){ refresh() }
        card(0){
            if(recentError.isNotEmpty())line("同步失败，点此重试",recentError,"刷新"){refresh()}
            if(token.isEmpty()){
                line("登录后同步设备","使用胖乖生活账号","设备"){login()}
            }else if(recent.isEmpty() && recentError.isEmpty()){
                line("暂无最近设备","第一次使用可直接扫码","设备")
            }else{
                val history=orders
                recent.forEach { d ->
                    val site=d.site.ifEmpty { history.firstOrNull { it.field("id")==d.id }?.field("site").orEmpty() }
                    line(d.name,site.ifEmpty{"淋浴设备"},"设备",if(fav.has(d.id))"已收藏" else ""){choose(d)}
                }
            }
            if(token.isNotEmpty()){
                line("我的收藏",if(fav.length()==0)"常用淋浴设备" else "已收藏 ${fav.length()} 台设备","星标"){
                    sheet("我的收藏",if(fav.length()==0)"在最近使用中点开设备，即可添加收藏。" else ""){
                        fav.keys().forEach { id ->
                            val device=Device.from(fav.getJSONObject(id))
                            line(device.name,device.site,"设备"){choose(device)}
                        }
                    }
                }
            }
        }
        section("本机最近订单")
        card(0){
            val last=orders.firstOrNull()
            if(last==null){
                line("本机暂无订单","查看本机记录或前往胖乖生活","订单"){go(1)}
            }else{
                val date=SimpleDateFormat("MM月dd日  HH:mm",Locale.CHINA).format(Date(last.optLong("time")))
                val amount=last.field("amount")
                val caption=if(amount.isEmpty())last.field("status") else "实付 ¥$amount"
                line(last.field("name"),last.field("site").ifEmpty {date},"订单",caption){go(1)}
            }
        }
    }
    private fun account(){
        card(4) {
            when{
                expired -> line("登录已失效","点此重新登录","我的"){ login() }
                token.isEmpty() -> line("手机号登录","使用胖乖生活账号","我的"){ login() }
                maskedPhone.isNotBlank() -> line("已登录",maskedPhone,"我的"){ logout() }
                state.field("owner").isNotBlank() -> line("已登录","点此补充手机号显示","我的"){ addPhoneDisplay() }
                else -> line("已登录","重新登录后可显示手机号","我的"){ logout() }
            }
            line("支付宝免密签约","在胖乖生活查看或开通","声明"){ signingHelp() }
        }
        if(!expired)favoriteSection()
        section("关于")
        card(0){
            line(getString(R.string.about_title,getString(R.string.app_name)),getString(R.string.about_motto),"关于"){
                startActivity(Intent(this@MainActivity,AboutActivity::class.java))
            }
            updateStatus=line("检查更新",updateSummary(),"刷新"){
                available?.let { showRelease(it) } ?: checkVersion(true)
            }
            line("GitHub 仓库",REPOSITORY,"开源"){openPage(PROJECT_URL)}
            line("问题反馈","邮箱、微信或 GitHub Issues","声明"){feedback()}
            line("用户协议","查看已同意的协议","声明"){ startActivity(TermsActivity.review(this@MainActivity)) }
        }
        val elapsed=lastCheck?.let { SystemClock.elapsedRealtime()-it } ?: Long.MAX_VALUE
        if(pending==null && elapsed>=6*60*60*1000L)checkVersion(false)
        if(token.isNotEmpty() || expired) content.button(if(expired)"清除本机记录" else "退出登录",primary=false){logout()}
    }
    private fun favoriteSection(){
        section("我的收藏")
        if(favorites.length()==0) card(0){line("暂无收藏","在最近使用中点开设备，即可收藏。","星标")}
        else favorites.keys().forEach { id ->
            val d=Device.from(favorites.getJSONObject(id))
            card(6){line(d.name,d.site,"收藏"){choose(d)}}
        }
    }
    private fun feedback(){
        val mail="mbd@dmtx.cn"
        val wechat="dmtx_cn"
        fun copy(value:String){
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("联系方式",value))
        }
        sheet("问题反馈","遇到问题可以通过以下方式联系大毛同学。请注明版本、操作步骤和错误码，隐去手机号、验证码和订单号。"){
            line("邮箱",mail,"我的"){
                try { startActivity(Intent(Intent.ACTION_SENDTO,Uri.parse("mailto:$mail"))) }
                catch(_:android.content.ActivityNotFoundException){copy(mail);tip("未安装邮件应用，邮箱已复制")}
            }
            line("微信 · 点击复制",wechat,"我的"){copy(wechat)}
            line("GitHub Issues","提交问题","开源"){openPage("$PROJECT_URL/issues/new")}
        }
    }
    private fun openOfficialApp(){
        val launch=packageManager.getLaunchIntentForPackage("com.qiekj.user")
        if(launch!=null){
            try {
                startActivity(launch)
                return
            }catch(_:android.content.ActivityNotFoundException){
                // The package may have been removed after resolving the intent.
            }catch(_:SecurityException){
                // A device policy may prevent launching the app.
            }
        }
        openPage("https://app.mi.com/details?id=com.qiekj.user")
    }
    private fun signingHelp(reason:String=""){
        val guidance="用同一手机号登录胖乖生活，进入「我的 → 设置 → 免密设置」，选择支付宝。请在支付宝阅读并确认协议。已经开通的账号可在官方应用核对状态。"
        val message=if(reason.isBlank())guidance else "$reason\n\n$guidance"
        sheet("支付宝免密签约",message){
            button("打开胖乖生活"){close();openOfficialApp()}
            if(needsAlipaySetup && token.isNotEmpty()){
                button("已在官方开通，允许重试",primary=false){
                    close()
                    val next=JSONObject(state.toString())
                    next.remove("needsAlipaySetup")
                    vault.save(next);state=next
                    render()
                }
            }
        }
    }
    private fun canAttemptWash():Boolean {
        if(!needsAlipaySetup)return true
        signingHelp("平台此前提示未开通支付宝免密支付，请先在官方应用完成签约。")
        return false
    }
    private fun updateSummary()=available?.let { "发现新版本 ${it.tag}，点击查看" }
        ?: "当前版本 v${BuildConfig.VERSION_NAME}"

    private fun checkVersion(manual:Boolean){
        if(manual){
            sheet("检查更新","正在从 GitHub 获取最新版本…"){}
            updateDialog=dialog
        }
        if(checking)return
        checking=true
        lastCheck=SystemClock.elapsedRealtime()
        // Keep GitHub traffic independent of the single-threaded order queue.
        kotlin.concurrent.thread(name="github-release"){
            val release=try { latestRelease() } catch(_:Exception) { null }
            runOnUiThread {
                if(isDestroyed || isFinishing)return@runOnUiThread
                checking=false
                if(release!=null)available=release.takeIf { it.newerThan(BuildConfig.VERSION_NAME) }
                updateStatus?.text=updateSummary()
                val waiting=updateDialog
                updateDialog=null
                if(waiting==null || waiting!==dialog || !waiting.isShowing)return@runOnUiThread
                if(!active){close();return@runOnUiThread}
                showRelease(release)
            }
        }
    }
    private fun showRelease(release:Release?){
        if(release==null){
            sheet("暂时无法检查更新","未能从 GitHub 获取版本信息，请稍后重试或直接查看发布页。"){
                button("重新检查"){checkVersion(true)}
                button("打开发布页",primary=false){openPage(LATEST_PAGE)}
            }
        }else if(release.newerThan(BuildConfig.VERSION_NAME)){
            val apk=release.download
            val hint=if(apk==null)"请前往 GitHub 发布页查看安装包。" else "下载后请打开 APK，按系统提示安装。"
            sheet("发现新版本 ${release.tag}","当前版本 v${BuildConfig.VERSION_NAME}\n$hint"){
                if(apk!=null)button("下载 APK"){openPage(apk)}
                button("查看发布说明",primary=apk==null){openPage(release.page)}
                button("重新检查",primary=false){checkVersion(true)}
            }
        }else{
            sheet("暂无新版本","当前版本 v${BuildConfig.VERSION_NAME}\nGitHub 最新版本 ${release.tag}"){
                button("查看发布说明"){openPage(release.page)}
            }
        }
    }
    private fun history(){
        pending?.let{pendingPanel(it)}
        card(4){
            line("查看官方订单","在胖乖生活查看该账号的历史订单","订单"){ openOfficialApp() }
        }
        if(expired){
            if(pending==null)card {line("登录已失效","重新登录后查看订单","我的"){login()}}
            return
        }
        section("本机记录",if(orders.isNotEmpty() && pending==null)"刷新" else ""){updateHistory(true)}
        if(orders.isEmpty()) card(1){line("本机暂无订单","通过本应用完成的订单会保存在这里","订单")}
        orders.forEach { o ->
            val whenText=SimpleDateFormat("MM月dd日  HH:mm",Locale.CHINA).format(Date(o.optLong("time")))
            card(7){
                val duration=durationText(o)
                line(o.field("name"),whenText+if(duration.isEmpty())"" else "  ·  "+duration,"订单"){
                    val number=if(o.field("orderNo").isBlank())"" else "\n订单号  "+o.field("orderNo")
                    sheet("订单详情",o.field("name")+number+"\n"+summary(o)+
                        (if(duration.isEmpty())"" else "\n"+duration)+"\n\n时长从解锁算起，包含暂停。如需核对扣款，请打开胖乖生活。"){
                        if(o.field("orderNo").isNotBlank())button("更新订单"){close();query(o)}
                    }
                }
                place(text(summary(o),15,true,blue),top=12)
            }
        }
    }
    private fun summary(o:JSONObject)=o.field("status")+if(o.field("amount").isNotEmpty()) "   实付 ¥"+o.field("amount") else ""
    private fun durationText(o:JSONObject)=if(o.has("durationMs"))"解锁时长 "+Rules.clock(o.optLong("durationMs")) else ""
    private fun sheet(title:String,desc:String,body:LinearLayout.()->Unit){
        close()
        val dlg=Dialog(this,android.R.style.Theme_Material_Light_Dialog_NoActionBar)
        dialog=dlg
        val sc=ScrollView(this)
        val b=box()
        b.setPadding(dp(23),dp(22),dp(23),dp(24))
        b.background=rounded(Color.WHITE,pageColor,r=24)
        val hd=box(true)
        hd.place(text(title,23,true),0,WRAP,0,1f)
        val x=box()
        x.place(Glyph(this,"关闭",muted),22,22)
        x.contentDescription="关闭";x.touch{queued=null;close()}
        hd.place(x,44,44)
        b.place(hd)
        if(desc.isNotBlank()) b.place(text(desc,15,false,muted),top=7)
        b.body()
        sc.addView(b)
        dlg.setContentView(sc)
        dlg.setOnDismissListener {
            if(dialog===dlg){
                dialog=null
                dialogShade.visibility=View.GONE
            }
        }
        dlg.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            // Dim the page and the refractive bar in the same view hierarchy.
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dlg.show()
        dialogShade.visibility=View.VISIBLE
        dlg.window?.setLayout(minOf(resources.displayMetrics.widthPixels-dp(32),dp(480)),WRAP)
    }
    private fun close(){
        val previous=dialog
        dialog=null
        dialogShade.visibility=View.GONE
        previous?.dismiss()
    }
    private fun logout(){
        if(pending!=null){tip("请先核实进行中的订单");return}
        sheet("退出登录","退出将清除本机的登录凭证、设备、收藏和订单记录。"){
            button("清除并退出"){
                close();vault.save(JSONObject());state=JSONObject();queued=null
                checkedHistory=false;recentError="";promptLogin=false;go(0)
            }
        }
    }
    private fun addPhoneDisplay(){
        sheet("补充手机号","输入当前登录的手机号。本机核对后只保存脱敏号码。"){
            val mobile=EditText(this@MainActivity).apply {
                hint="当前账号的手机号"
                inputType=InputType.TYPE_CLASS_PHONE
                isSingleLine=true
                importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
            }
            place(mobile,h=55,top=10)
            button("确认"){
                val number=mobile.text.toString().trim()
                val display=Rules.maskPhone(number)
                if(display==null){
                    tip("请填写 11 位手机号")
                    return@button
                }
                if(token.isEmpty() || state.field("owner")!=accountKey(number)){
                    tip("这个号码与当前登录账号不一致")
                    return@button
                }
                save("maskedPhone",display)
                close()
                render()
            }
        }
    }
    private fun login(){
        promptLogin=false
        val warning=if(pending!=null)"\n请先核对机器是否在出水。重新登录后只恢复核对，不会重复启动。" else ""
        val hint=when {
            expired -> state.field("reauth")+warning
            queued!=null -> "已识别设备码，登录后继续核对设备。"
            else -> "验证码由胖乖生活发送，登录凭证仅保存在本机。"
        }
        sheet(if(expired)"重新登录" else "手机号登录",hint){
            fun input(hint:String,type:Int):EditText=EditText(this@MainActivity).apply{
                this.hint=hint;inputType=type;isSingleLine=true;textSize=17f
                setTextColor(ink);setHintTextColor(muted);setPadding(dp(16),0,dp(12),0)
                background=rounded(Color.WHITE,0xbfffffff.toInt(),r=17)
            }
            val mobile=input("手机号",InputType.TYPE_CLASS_PHONE)
            val pin=input("短信验证码",InputType.TYPE_CLASS_NUMBER)
            place(mobile,h=55,top=20)
            val row=box(true)
            row.place(pin,0,55,0,1f)
            val send=text("获取验证码",14,true,blue,true)
            row.place(send,112,55)
            place(row,top=10)
            val owner=state.field("owner")
            val confirmOriginal=if(expired && owner.isEmpty() &&
                (pending!=null || favorites.length()>0 || orders.isNotEmpty())){
                CheckBox(this@MainActivity).apply {
                    text="确认使用原账号恢复本机收藏与订单"
                    setTextColor(ink)
                    place(this,top=10)
                }
            }else null
            fun valid():Boolean {
                val phone=mobile.text.toString()
                if(Rules.maskPhone(phone)==null){tip("请填写 11 位手机号");return false}
                if(expired && owner.isNotEmpty() && owner!=accountKey(phone)){
                    tip("请使用原手机号恢复本机记录。");return false
                }
                return true
            }
            dialog?.setOnCancelListener { queued=null }
            send.touch{
                if(!valid())return@touch
                if(SystemClock.elapsedRealtime()-lastSMS<60000 && lastSMS>0){tip("请稍后再试");return@touch}
                val phone=mobile.text.toString()
                send.text="发送中"
                task("",{try { Platform().sms(phone) } finally {ui.post{send.text="获取验证码"}}}){
                    lastSMS=SystemClock.elapsedRealtime();tip("验证码已发送")
                    val tick=object:Runnable{
                        override fun run(){
                            if(!send.isAttachedToWindow)return
                            val left=60-(SystemClock.elapsedRealtime()-lastSMS)/1000
                            send.text=if(left>0)"${left} 秒" else "重新发送"
                            if(left>0) send.postDelayed(this,1000)
                        }
                    }
                    tick.run()
                }
            }
            button("登录",top=20){
                if(!valid())return@button
                if(confirmOriginal?.isChecked==false){tip("请确认使用原账号");return@button}
                if(!pin.text.toString().matches(Regex("[0-9]{4,8}"))){tip("请检查验证码");return@button}
                val phone=mobile.text.toString();val code=pin.text.toString()
                close()
                task("正在登录",{Platform().login(phone,code)}) {
                    val next=JSONObject(state.toString()).put("session",it)
                        .put("owner",accountKey(phone)).put("maskedPhone",Rules.maskPhone(phone))
                    if(expired)next.remove("recent")
                    next.remove("reauth")
                    vault.save(next);state=next;tab=0
                    recentError="";checkedHistory=false
                    val sn=queued;queued=null
                    when {
                        pending!=null -> {render();schedule(500)}
                        sn==null -> refresh()
                        else -> resolve(sn)
                    }
                }
            }
        }
    }
    private fun accountKey(phone:String)=android.util.Base64.encodeToString(
        java.security.MessageDigest.getInstance("SHA-256").digest(phone.toByteArray()),android.util.Base64.NO_WRAP)

    private fun refresh(){
        if(token.isEmpty()){login();return}
        task("正在同步最近设备",{api.recent()},failed={
            recentError=recentFailure(it)
            render()
            updateHistory()
        }) { list ->
            recentError=""
            save("recent",JSONArray(list.map{it.json()}));render()
            updateHistory()
        }
    }
    private fun recentFailure(error:Throwable)=when(error){
        is Notice -> error.reason
        is java.net.SocketTimeoutException -> "连接平台超时，请稍后重试。"
        is java.io.IOException -> "暂时无法连接平台，请检查网络后重试。"
        else -> "平台返回的设备数据无法读取，仍可扫码。"
    }
    private fun scanner(){
        if(canAttemptWash())startActivityForResult(Intent(this,ScanActivity::class.java),12)
    }
    @Deprecated("Platform result callback")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==READ_TERMS){
            if(resultCode==RESULT_OK && TermsConsent.accepted(this)){
                if(!::root.isInitialized)initializeMain(null)
            }else finish()
            return
        }
        if(!::root.isInitialized)return
        if(requestCode==12 && resultCode==RESULT_OK){
            val sn=data?.getStringExtra("sn") ?: return
            if(token.isEmpty()){ queued=sn;login() } else resolve(sn)
        }
    }
    private fun resolve(sn:String) {
        if(!canAttemptWash())return
        task("正在核对扫码设备",{api.inspect(api.scan(sn))}) {
            render()
            confirm(it)
            updateHistory()
        }
    }
    private fun choose(d:Device){
        if(token.isEmpty()){queued=null;login();return}
        if(pending!=null){go(0);return}
        sheet(d.name,d.site.ifBlank { "最近使用的设备" }){
            button("核对设备"){close();task("正在读取设备信息",{api.inspect(d)}){render();confirm(it)}}
            button(if(favorites.has(d.id)) "取消收藏" else "收藏设备","收藏",false){close();favorite(d)}
        }
    }
    private fun favorite(d:Device){
        val fav=favorites
        if(fav.has(d.id))fav.remove(d.id) else fav.put(d.id,d.json())
        save("favorites",fav);render()
    }
    private fun confirm(r:Ready){
        if(!active || pending!=null){tip("请返回首页重新选择设备");return}
        val checkedAt=SystemClock.elapsedRealtime()
        sheet("确认洗浴",r.device.site+"  "+r.device.name+"\n\n请在现场确认设备。继续会核对后付渠道并启动计费，可能触发已签约的免密扣款。结束时请长按设备结束键。"){
            button("确认并开始计费用水",top=20){
                close()
                if(SystemClock.elapsedRealtime()-checkedAt > 60000)tip("请重新核对设备") else startUse(r)
            }
            button(if(favorites.has(r.device.id)) "取消收藏" else "收藏设备","收藏",false){close();favorite(r.device)}
            button("查看支付宝签约",primary=false){signingHelp()}
        }
    }
    private fun pendingPanel(o:JSONObject){
        val running=o.field("phase")=="running"
        val waiting=o.field("phase") in setOf("detail","settling","lookup")
        content.place(Drop(this),h=if(resources.configuration.screenHeightDp<760)115 else 158,top=8)
        card {
            val title=when {
                running && o.optInt("failures")>0 -> "正在重新连接"
                running -> "洗浴中"
                waiting -> "正在核对账单"
                else -> "设备状态待核实"
            }
            place(text(title,22,true,ink,true))
            place(text(o.field("name"),16,true,blue,true),top=6)
            if(running || o.has("durationMs")){
                val ms=if(running)elapsed(o) else o.optLong("durationMs")
                val clock=text(Rules.clock(ms),40,true,ink,true).apply { fontFeatureSettings="tnum" }
                place(clock,top=12)
                place(text("解锁时长 · 包含暂停",13,false,muted,true),top=2)
                if(running){clockText=clock;tick.run()}
            }
            val note=when{
                running -> "结束洗浴时，请长按设备上的结束键。"
                waiting -> "正在查询结算结果。账单稍后也可在订单页刷新。"
                else -> "请在设备上核对是否已结束，避免重复启动。"
            }
            place(text(note,14,false,muted,true),top=16)
            if(expired)button("重新登录并核对","我的",top=18){login()}
            else button("刷新状态","刷新",top=18){recover(true)}
            button("未用水，退出本次",primary=false){leave(o,true)}
            place(text("设备已结束，稍后核对账单",14,true,muted,true).apply {
                touch {leave(o,false)}
            },h=46,top=4)
        }
    }
    private fun leave(o:JSONObject,unused:Boolean){
        sheet(if(unused)"确认未出水" else "确认设备已结束",
            "请先确认机器已结束或已回到待机画面。退出只结束本机计时，不会关闭设备、取消订单或停止计费。稍后仍可在订单页核对。"){
            button("设备已停止，返回首页"){
                close()
                val current=pending ?: return@button
                if(current.field("time")!=o.field("time"))return@button
                val saved=stopped(current).put("phase","archived")
                    .put("status",if(unused)"自报未用水 · 账单待核实" else "已结束 · 账单待核实")
                archive(saved,0)
            }
            button("继续查看",primary=false){close();schedule()}
        }
    }
    private fun stopped(o:JSONObject):JSONObject {
        val copy=JSONObject(o.toString())
        if(!copy.has("durationMs") && o.field("phase")=="running")copy.put("durationMs",elapsed(o))
        return copy
    }
    private fun startUse(r:Ready){
        if(pending!=null || token.isEmpty() || !canAttemptWash())return
        tab=0
        task("正在检查设备与后付渠道",{api.prepare(r)}){
            if(!active){render();return@task}
            val o=r.device.json().put("sku",r.sku).put("time",System.currentTimeMillis()).put("phase","starting")
            save("pending",o)
            task("正在启动，请勿重复操作",{api.unlock(r.sku)}){
                save("pending",JSONObject(o.toString()).put("orderNo",it).put("phase","running")
                    .put("time",System.currentTimeMillis()).put("ticks",SystemClock.elapsedRealtime()))
                save("recent",JSONArray((listOf(r.device)+recents.filter{d->d.id!=r.device.id}).take(30).map{d->d.json()}))
                render();schedule()
            }
        }
    }
    private fun recover(manual:Boolean=false){
        if(token.isEmpty())return
        val o=pending ?: return
        ui.removeCallbacks(poll)
        if(o.field("phase")!="running"){
            if(o.field("orderNo").isBlank()){
                tip("启动结果未知，请在设备上确认已停止后退出")
            }else query(o)
            return
        }
        task("",{api.sync(o.need("sku"))},failed={
            val failures=(o.optInt("failures")+1).coerceAtMost(5)
            save("pending",JSONObject(o.toString()).put("failures",failures))
            render()
            if(manual || failures==1)tip("暂时无法获取状态，将自动重试")
            schedule((3000L*failures).coerceAtMost(15000))
        }){ sync ->
            val status=sync.field("workStatus")
            val id=sync.field("identify")
            val expected=o.field("orderNo")
            when(Rules.sync(status,id,expected)){
                SyncAction.WAIT -> {
                    if(o.has("failures")){
                        val copy=JSONObject(o.toString())
                        copy.remove("failures")
                        save("pending",copy)
                        render()
                    }
                    if(manual)tip("设备仍在使用中")
                    schedule()
                }
                SyncAction.SETTLE -> {
                    close()
                    // Persist the transition first. A restart may only query this order.
                    val after=stopped(o).put("phase","settling").put("ended",true)
                        .put("zero",Rules.endedZero(status,sync.field("amount"),expected,id))
                    save("pending",after)
                    render()
                    task("",{api.after(id)},failed={
                        val lookup=JSONObject(after.toString()).put("phase","lookup")
                        save("pending",lookup)
                        render()
                        schedule(900)
                    }){ orderId ->
                        val next=JSONObject(after.toString()).put("phase","detail").put("orderId",orderId)
                        save("pending",next)
                        query(next)
                    }
                }
                SyncAction.VERIFY -> {
                    val next=JSONObject(o.toString()).put("phase","unknown")
                    save("pending",next)
                    render()
                    schedule(1000)
                }
            }
        }
    }

    private fun query(o:JSONObject){
        val current=pending?.field("time")==o.field("time")
        if(current)ui.removeCallbacks(poll)
        task(if(current)"" else "正在查询订单",{api.detail(o)},failed={ err ->
            if(current)lookupFailed(o,err is NoDetail)
            else {
                render()
                tip(if(err is NoDetail)"暂未查到账单，请稍后刷新" else (err as? Notice)?.reason ?: "暂时无法更新账单")
            }
        }) { detail ->
            if(current && detail.field("amount").isBlank() && detail.field("status") in
                setOf("支付待核实","已完成 · 支付待核实","未支付","已支付") && o.optInt("checks")<2){
                save("pending",detail.put("phase","detail").put("checks",o.optInt("checks")+1))
                render()
                schedule(2800)
            } else archive(detail.put("phase","archived"))
        }
    }
    private fun lookupFailed(o:JSONObject,missing:Boolean){
        val tries=o.optInt("checks")+1
        val ended=o.optBoolean("ended") || o.field("phase") in setOf("settling","detail","lookup")
        val zero=o.optBoolean("zero") && o.field("orderId").isBlank()
        val action=Rules.lookup(ended,zero,missing,tries)
        val next=JSONObject(o.toString()).put("checks",tries)
        when(action){
            Lookup.RETRY -> {
                save("pending",next)
                render()
                schedule(3000L*tries)
            }
            Lookup.VERIFY -> {
                save("pending",next.put("phase","verify"))
                render()
                tip("未能确认设备状态。请核对机器，已停止可退出本次。")
            }
            Lookup.NO_BILL,Lookup.DEFER -> {
                val noBill=action==Lookup.NO_BILL
                if(next.field("status").isBlank())
                    next.put("status",if(noBill)"设备已结束 · 暂无账单" else "已结束 · 账单待核实")
                archive(next.put("phase","archived"),if(noBill)0 else 1)
                tip(if(noBill)"设备已结束，暂未查到账单" else "设备已结束，稍后可在订单页刷新")
            }
        }
    }
    // Historical refresh is read-only. It never starts water or submits settlement.
    private fun updateHistory(force:Boolean=false){
        if(frozen || busy || checkingAccount || token.isBlank() || pending!=null || (checkedHistory && !force))return
        val rows=orders.filter { it.field("orderNo").isNotEmpty() &&
            (force || it.field("amount").isBlank() || !it.has("durationMs"))
        }.take(if(force)8 else 3)
        if(rows.isEmpty())return
        checkedHistory=true
        val client=api
        val previous=token
        jobs.execute {
            var failure:Notice?=null
            val updates=mutableMapOf<String,JSONObject>()
            for(row in rows){
                try {
                    val fresh=client.detail(row)
                    updates[fresh.field("time")]=fresh
                }catch(e:Notice){
                    failure=e
                    if(e.expired)break
                }catch(_:Exception){ /* A missing receipt does not invalidate a session. */ }
            }
            ui.post {
                if(isDestroyed || isFinishing || frozen || token!=previous)return@post
                val error=failure
                if(error?.expired==true && !busy && pending==null){
                    try { expireSession(error,previous) } catch(_:Exception) { frozen=true;render() }
                    return@post
                }
                if(updates.isNotEmpty() && pending==null){
                    try {
                        save("orders",JSONArray(orders.map { old ->
                            val fresh=updates[old.field("time")]
                            if(fresh==null || fresh.field("orderNo")!=old.field("orderNo")) old
                            else if(old.field("amount").isNotBlank() && fresh.field("amount").isBlank() &&
                                fresh.field("status").contains("待核实"))old
                            else fresh
                        }))
                        if((tab==1 || tab==0) && !busy && dialog?.isShowing!=true)render()
                    } catch(_:Exception){tip("未能保存订单，请稍后刷新")}
                }
                if(force)tip(error?.reason ?: if(updates.isEmpty())"暂未查到可更新的账单" else "已更新可查询的订单")
            }
        }
    }
    private fun archive(o:JSONObject,destination:Int=1){
        val same=pending?.field("time")==o.field("time")
        if(same){close();ui.removeCallbacks(poll)}
        val next=JSONObject(state.toString())
        if(same)next.remove("pending")
        next.put("orders",JSONArray((listOf(o)+orders.filter{it.field("time")!=o.field("time")})
            .sortedByDescending { it.optLong("time") }.take(80)))
        vault.save(next);state=next;go(destination)
    }
}

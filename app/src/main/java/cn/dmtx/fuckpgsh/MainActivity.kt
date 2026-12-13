package cn.dmtx.fuckpgsh

import android.app.*
import android.content.Intent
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
private val jobs=Executors.newSingleThreadExecutor()

class MainActivity:Activity(){
    private val ui=Handler(Looper.getMainLooper())
    private val vault by lazy { Vault(applicationContext) }
    private var state=JSONObject()
    private val token get()=state.field("session")
    private val api get()=Platform(token)
    private val pending get()=state.optJSONObject("pending")
    private val recents get()=state.optJSONArray("recent")?.objects()?.map { Device.from(it) }.orEmpty()
    private val orders get()=state.optJSONArray("orders")?.objects().orEmpty()
    private val favorites get()=state.optJSONObject("favorites") ?: JSONObject()
    private lateinit var root:FrameLayout
    private lateinit var surface:FrameLayout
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
    private val tabs=listOf("首页","订单","我的")
    private fun tip(msg:String)=Toast.makeText(this,msg,Toast.LENGTH_LONG).show()
    private fun save(key:String,value:Any?){
        val next=JSONObject(state.toString()).put(key,value)
        vault.save(next)
        state=next
    }
    override fun onCreate(s:Bundle?){
        super.onCreate(s)
        window.setDecorFitsSystemWindows(false)
        root=FrameLayout(this)
        root.addView(Sea(this))
        surface=FrameLayout(this)
        root.addView(surface)
        setContentView(root)
        root.setOnApplyWindowInsetsListener { _,ins ->
            val b=ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            surface.setPadding(b.left,b.top,b.right,b.bottom)
            ins
        }
        tab=s?.getInt("tab") ?: 0

        try { state=vault.load() } catch(_:Exception) { frozen=true }
        render()
        if(!frozen && token.isNotEmpty() && pending==null && recents.isEmpty() && s==null) refresh()
    }
    override fun onSaveInstanceState(out:Bundle) {
        out.putInt("tab",tab)
        super.onSaveInstanceState(out)
    }
    override fun onResume(){
        super.onResume()
        active=true
        if(!busy && !frozen) {
            runCatching { state=vault.load() }.onFailure { frozen=true }
            render()
            schedule()
            if(pending==null) updateHistory()
        }
    }
    override fun onPause(){ active=false;ui.removeCallbacks(poll);ui.removeCallbacks(tick);super.onPause() }
    override fun onDestroy(){ dialog?.dismiss();ui.removeCallbacks(poll);ui.removeCallbacks(tick);super.onDestroy() }
    private fun schedule(delay:Long=3000){
        ui.removeCallbacks(poll)
        if(active && pending?.field("phase") in setOf("running","settling","detail","lookup","unknown"))
            ui.postDelayed(poll,delay)
    }
    private fun <T> task(label:String,work:()->T,failed:((Throwable)->Unit)?=null,done:(T)->Unit){
        if(busy || frozen)return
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
                        if(failed!=null){ failed(it);return@fold }
                        render()
                        val msg=(it as? Notice)?.reason ?: if(pending!=null) "订单状态待核实，请勿重复启动" else "请求失败，请检查网络或使用胖乖生活核实"
                        tip(msg)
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
        } else Lens(b,34,.62f)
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
        v.background=Lens(v,27,.59f)
        v.setPadding(dp(20),dp(19),dp(20),dp(19))
        v.body()
        content.place(v,top=top)
    }
    private fun section(title:String,action:String="",click:()->Unit={}){
        val b=box(true)
        b.place(text(title,19,true),0,WRAP,0,1f)
        if(action.isNotEmpty()) b.place(text(action,14,true,blue,true).apply { touch(click);minWidth=dp(52) },WRAP,46)
        content.place(b,h=46,top=18)
    }
    private fun LinearLayout.line(s:String,small:String,kind:String,click:(()->Unit)?=null):TextView{
        val row=box(true)
        val badge=box()
        badge.background=rounded(0xc5ffffff.toInt(),0x80e9f7ff.toInt(),r=17)
        badge.place(Glyph(this@MainActivity,kind,blue),24,24)
        row.place(badge,48,48)
        val words=box()
        words.setPadding(dp(13),0,dp(8),0)
        words.place(text(s,16,true))
        val subtitle=text(small,13,false,muted)
        if(small.isNotEmpty()) words.place(subtitle,top=5)
        row.place(words,0,WRAP,0,1f)
        if(click!=null){
            row.place(Glyph(this@MainActivity,"更多",muted),19,19)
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
        surface.removeAllViews()
        val shell=box().apply{clipToPadding=false;clipChildren=false}
        surface.addView(shell,FrameLayout.LayoutParams(MATCH,MATCH,Gravity.CENTER).apply{
            width=minOf(resources.displayMetrics.widthPixels,dp(540))
        })
        shell.setPadding(dp(22),0,dp(22),dp(13))
        val scroll=ScrollView(this).apply{isVerticalScrollBarEnabled=false;clipToPadding=false}
        content=box()
        content.setPadding(dp(2),dp(18),dp(2),dp(22))
        scroll.addView(content,FrameLayout.LayoutParams(MATCH,WRAP))
        shell.place(scroll,MATCH,0,0,1f)
        val head=box(true)
        if(tab==0) {
            head.place(ImageView(this).apply{setImageResource(R.drawable.icon);background=rounded(Color.WHITE,Color.WHITE,r=11);clipToOutline=true},33,33)
            head.place(text("  "+getString(R.string.app_name),23,true).apply{letterSpacing=-.035f},0,WRAP,0,1f)
            val login=box(true)
            login.background=Lens(login,23)
            login.place(Glyph(this,"我的",blue),17,17)
            login.place(text(if(token.isEmpty())"  登录" else "  账号",14,true,blue),WRAP)
            login.touch { if(token.isEmpty())login() else go(2) }
            head.place(login,83,43)
        }else{
            head.place(text(if(tab==1)"洗浴订单" else "我的",28,true),0,WRAP,0,1f)
        }
        content.place(head,h=50)
        if(frozen)card {place(text("本地数据暂时无法读取，请在胖乖生活核对订单后重启应用。"))}
        else if(loading.isNotBlank()){
            card(42){place(ProgressBar(this@MainActivity),38,38);place(text(loading,16,true,ink,true),top=16)}
        }else when(tab) {
            0 -> home()
            1 -> history()
            else -> account()
        }
        val nav=box(true)
        nav.background=Lens(nav,38,.38f)
        nav.setPadding(dp(7),dp(7),dp(7),dp(7))
        nav.elevation=dp(5).toFloat();nav.outlineSpotShadowColor=0x75477fc1
        tabs.forEachIndexed { i,label ->
            val color=if(i==tab)blue else muted
            val item=box()
            if(i==tab) item.background=rounded(0xfaffffff.toInt(),0xafffffff.toInt(),r=32)
            item.place(Glyph(this,label,color),22,22)
            item.place(text(label,12,i==tab,color,true),top=3)
            item.touch{go(i)}
            nav.place(item,0,MATCH,0,1f)
        }
        shell.place(nav,h=74)
    }
    private fun go(index:Int){tab=index;render();if(index==1 && pending==null)updateHistory()}
    private fun home(){
        val h=resources.configuration.screenHeightDp
        val p=pending
        if(p!=null){pendingPanel(p);return}
        val drop=Drop(this)
        drop.alpha=.65f
        drop.translationY=dp(12).toFloat()
        drop.animate().alpha(1f).translationY(0f).setDuration(420).start()
        content.place(drop,h=(h*.286f).toInt().coerceIn(152,288),top=if(h>800)20 else 4)
        content.place(text("扫码洗浴",30,true,ink,true))
        content.place(text("扫描设备屏幕上的二维码",15,false,muted,true),top=8)
        content.button("扫一扫","扫码",top=23){ scanner() }
        section("最近使用",if(token.isEmpty()) "" else "刷新"){ refresh() }
        if(token.isEmpty()){
            card(2) { line("登录后同步设备","常用浴室，下次直接选","设备"){login()} }
        } else if(recents.isEmpty()){
            card(2){line("还没有使用记录","首次使用请扫描设备二维码","设备"){scanner()}}
        } else {
            val fav=favorites
            recents.sortedByDescending { fav.has(it.id) }.forEach { d ->
                card(7){line(d.name,if(fav.has(d.id)) "已收藏  ·  "+d.site.ifEmpty{"用水设备"} else d.site.ifEmpty{"用水设备"},if(fav.has(d.id))"收藏" else "设备"){choose(d)}}
            }
        }
    }
    private fun account(){
        card(24) { line(if(token.isEmpty()) "手机号登录" else "已登录",if(token.isEmpty()) "使用胖乖生活账号" else "登录凭证已在本机加密","我的"){ if(token.isEmpty())login() else logout() } }
        section("我的收藏")
        if(favorites.length()==0) card(0){place(text("点开设备即可收藏，换设备时请核对编号。",14,false,muted))}
        else favorites.keys().forEach { id ->
            val d=Device.from(favorites.getJSONObject(id))
            card(6){line(d.name,d.site,"收藏"){choose(d)}}
        }
        section("关于")
        card(0){
            line(getString(R.string.about_title,getString(R.string.app_name)),getString(R.string.about_motto),"关于"){
                startActivity(Intent(this@MainActivity,AboutActivity::class.java))
            }
            place(View(this@MainActivity),h=18)
            updateStatus=line("检查更新",updateSummary(),"刷新"){
                available?.let { showRelease(it) } ?: checkVersion(true)
            }
            place(View(this@MainActivity),h=18)
            line("GitHub 仓库",REPOSITORY,"开源"){openPage(PROJECT_URL)}
        }
        val elapsed=lastCheck?.let { SystemClock.elapsedRealtime()-it } ?: Long.MAX_VALUE
        if(pending==null && elapsed>=6*60*60*1000L)checkVersion(false)
        if(token.isNotEmpty()) content.button("退出登录",primary=false){logout()}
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
        section("本机记录",if(orders.isNotEmpty() && pending==null)"刷新" else ""){updateHistory(true)}
        if(orders.isEmpty()) card(1){line("暂无订单","洗浴结束后可在这里查看","订单")}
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
        b.background=rounded(0xfff8fdff.toInt(),0xffe0edff.toInt(),r=32)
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
        dlg.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setDimAmount(.28f)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dlg.show()
        dlg.window?.setLayout(minOf(resources.displayMetrics.widthPixels-dp(32),dp(480)),WRAP)
    }
    private fun close(){dialog?.dismiss();dialog=null}
    private fun logout(){
        if(pending!=null){tip("请先核实进行中的订单");return}
        sheet("退出登录","退出将清除本机的登录凭证、设备、收藏和订单记录。"){
            button("清除并退出"){close();vault.save(JSONObject());state=JSONObject();queued=null;go(0)}
        }
    }
    private fun login(){
        sheet("手机号登录",if(queued!=null)"已识别设备码，登录后继续核对设备。" else "验证码由胖乖生活发送，登录凭证仅保存在本机。"){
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
            fun valid()=mobile.text.toString().matches(Regex("1[0-9]{10}"))
            dialog?.setOnCancelListener { queued=null }
            send.touch{
                if(!valid()){tip("请填写 11 位手机号");return@touch}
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
                if(!valid() || !pin.text.toString().matches(Regex("[0-9]{4,8}"))){tip("请检查手机号和验证码");return@button}
                val phone=mobile.text.toString();val code=pin.text.toString()
                close()
                task("正在登录",{Platform().login(phone,code)}) {
                    save("session",it);tab=0
                    val sn=queued;queued=null
                    if(sn==null)refresh() else resolve(sn)
                }
            }
        }
    }
    private fun refresh(){
        task("正在同步最近设备",{api.recent()}) { list ->
            save("recent",JSONArray(list.map{it.json()}));render()
        }
    }
    private fun scanner(){startActivityForResult(Intent(this,ScanActivity::class.java),12)}
    @Deprecated("Platform result callback")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==12 && resultCode==RESULT_OK){
            val sn=data?.getStringExtra("sn") ?: return
            if(token.isEmpty()){ queued=sn;login() } else resolve(sn)
        }
    }
    private fun resolve(sn:String) {
        task("正在核对扫码设备",{api.inspect(api.scan(sn))}) {render();confirm(it)}
    }
    private fun choose(d:Device){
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
        sheet("确认洗浴",r.device.site+"  "+r.device.name+"\n\n请在现场确认设备。继续会请求开通后付渠道并启动计费，费用按平台规则结算，可能触发已签约的免密扣款。结束时请长按设备结束键。"){
            button("确认并开始计费用水",top=20){
                close()
                if(SystemClock.elapsedRealtime()-checkedAt > 60000)tip("请重新核对设备") else startUse(r)
            }
            button(if(favorites.has(r.device.id)) "取消收藏" else "收藏设备","收藏",false){close();favorite(r.device)}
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
            button("刷新状态","刷新",top=18){recover(true)}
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
        if(pending!=null || token.isEmpty())return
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
        if(frozen || busy || token.isBlank() || pending!=null || (checkedHistory && !force))return
        val rows=orders.filter { it.field("orderNo").isNotEmpty() &&
            (force || (it.field("orderId").isNotBlank() && (it.field("amount").isBlank() || !it.has("durationMs"))))
        }.take(if(force)8 else 3)
        if(rows.isEmpty())return
        checkedHistory=true
        val client=api
        val previous=token
        jobs.execute {
            val updates=rows.mapNotNull { row ->
                runCatching { client.detail(row) }.getOrNull()
            }.associateBy { it.field("time") }
            ui.post {
                if(isDestroyed || isFinishing || frozen || token!=previous)return@post
                if(updates.isNotEmpty() && pending==null){
                    try {
                        save("orders",JSONArray(orders.map { old ->
                            val fresh=updates[old.field("time")]
                            if(fresh==null || fresh.field("orderNo")!=old.field("orderNo")) old
                            else if(old.field("amount").isNotBlank() && fresh.field("amount").isBlank() &&
                                fresh.field("status").contains("待核实"))old
                            else fresh
                        }))
                        if(tab==1 && !busy && dialog==null)render()
                    } catch(_:Exception){tip("未能保存订单，请稍后刷新")}
                }
                if(force)tip(if(updates.isEmpty())"暂未查到可更新的账单" else "已更新可查询的订单")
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

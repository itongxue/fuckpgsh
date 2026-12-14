package cn.dmtx.fuckpgsh

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.animation.DecelerateInterpolator
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.text.Editable
import android.text.TextWatcher

internal object TermsConsent {
    const val revision=1
    const val phrase="我已阅读并同意《用户协议》"

    fun ready(readToEnd:Boolean,checked:Boolean,input:String)=
        readToEnd && checked && input.trim()==phrase

    private fun prefs(context:Context)=context.getSharedPreferences("terms",Context.MODE_PRIVATE)
    fun accepted(context:Context)=prefs(context).getInt("accepted_revision",0)==revision
    fun save(context:Context)=prefs(context).edit().putInt("accepted_revision",revision).commit()
}

class TermsActivity:Activity(){
    companion object {
        private const val REVIEW="review"
        fun review(context:Context)=Intent(context,TermsActivity::class.java).putExtra(REVIEW,true)
    }

    private fun column()=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
    private fun label(value:String,size:Float,bold:Boolean=false,color:Int=ink)=TextView(this).apply {
        text=value
        textSize=size
        setTextColor(color)
        typeface=Typeface.create(Typeface.DEFAULT,if(bold)660 else 420,false)
        setLineSpacing(0f,1.27f)
    }
    private fun LinearLayout.add(view:View,top:Int=0){
        addView(view,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(top) })
    }
    private fun rounded(fill:Int,radius:Int,stroke:Int?=null)=GradientDrawable().apply {
        setColor(fill)
        cornerRadius=dp(radius).toFloat()
        if(stroke!=null)setStroke(dp(1),stroke)
    }
    private fun card(fill:Int=Color.WHITE)=column().apply {
        setPadding(dp(19),dp(17),dp(19),dp(18))
        background=rounded(fill,16)
    }
    private fun actionButton(value:String,primary:Boolean)=Button(this).apply {
        text=value
        isAllCaps=false
        textSize=16f
        minimumHeight=dp(48)
        stateListAnimator=null
        setPadding(dp(12),dp(9),dp(12),dp(9))
        val surface=rounded(if(primary)blue else 0x00ffffff,14)
        background=RippleDrawable(ColorStateList.valueOf(if(primary)0x38ffffff else 0x171e272f),
            surface,rounded(Color.WHITE,14))
        setTextColor(if(primary)Color.WHITE else muted)
    }
    private fun addSection(doc:LinearLayout,title:String,body:String){
        if(doc.childCount>0){
            val rule=View(this).apply { setBackgroundColor(0xffefeff0.toInt()) }
            doc.addView(rule,LinearLayout.LayoutParams(-1,dp(1)).apply {topMargin=dp(16)})
        }
        doc.add(label(title,17f,true).apply { isAccessibilityHeading=true },if(doc.childCount==0)0 else 14)
        doc.add(label(body,15f,color=0xff45484d.toInt()),5)
    }

    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        val review=intent.getBooleanExtra(REVIEW,false)
        window.setDecorFitsSystemWindows(false)

        val root=FrameLayout(this).apply{setBackgroundColor(pageColor)}
        val outer=column()
        root.addView(outer,FrameLayout.LayoutParams(-1,-1,Gravity.CENTER))
        root.setOnApplyWindowInsetsListener { _,insets ->
            val bounds=insets.getInsets(WindowInsets.Type.systemBars() or
                WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            root.setPadding(bounds.left,bounds.top,bounds.right,bounds.bottom)
            insets
        }
        root.addOnLayoutChangeListener { v,_,_,_,_,_,_,_,_ ->
            val inset=((v.width-v.paddingLeft-v.paddingRight-dp(550))/2).coerceAtLeast(0)
            outer.setPadding(dp(20)+inset,0,dp(20)+inset,0)
        }

        val scroll=ScrollView(this).apply {
            isFillViewport=true
            isFocusableInTouchMode=true
            isVerticalScrollBarEnabled=false
        }
        val content=column().apply {setPadding(0,dp(12),0,dp(22))}
        scroll.addView(content)
        outer.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))

        val intro=card(0xffe5f7e9.toInt())
        intro.add(label("FuckPGSH",13f,true,0xff35634a.toInt()))
        intro.add(label("用户协议",27f,true).apply {isAccessibilityHeading=true},3)
        intro.add(label(
            if(review)"第 ${TermsConsent.revision} 版" else "读到末尾后，填写确认语并勾选同意。",
            15f,color=0xff3b5a46.toInt()
        ),4)
        content.add(intro)

        val document=card()
        addSection(document,"这个应用能做什么",
            "FuckPGSH 是大毛同学做的第三方校园洗浴工具，帮你扫码、找设备和核对订单。账号、设备、价格和订单由胖乖生活及其服务方管理。请用自己的账号和有权使用的设备。")
        addSection(document,"签约和扣费",
            "如果设备需要支付宝免密或后付，请到官方页面查看并确认协议。同意本页的用户协议不会开通免密。启动前请核对机器和收费提示，实付金额和退款在官方账单里查看。")
        addSection(document,"洗完以后",
            "洗完请按机器上的结束键。遇到断网、机器没反应或账单迟迟没出来，先看机器有没有停止，再到胖乖生活核对。拿不准时，先别重复启动。")
        addSection(document,"账号和相机",
            "相机用于扫机器上的设备码，二维码图像在手机上识别。应用会向胖乖生活发送登录、查设备和查订单所需的信息。登录凭证、收藏和本机订单加密保存在手机上。检查更新时会访问 GitHub。")
        addSection(document,"查账和反馈",
            "这里能看到本机记录，完整历史请到胖乖生活查看。遇到问题可以从「我的 → 问题反馈」联系大毛同学。发截图前请遮住验证码、登录凭证和完整订单号。")
        addSection(document,"以后还想看",
            "同意后，协议版本会保存在本机。在「我的 → 用户协议」可以随时再看。")
        content.add(document,12)

        if(review){
            content.add(actionButton("返回",false).apply {setOnClickListener {finish()}},8)
            setContentView(root)
            return
        }

        val endMarker=label("滑到这里就可以确认",13f,color=muted).apply {
            gravity=Gravity.CENTER
        }
        content.add(endMarker,10)
        val confirmation=card().apply {visibility=View.GONE}
        confirmation.add(label("确认后开始使用",18f,true).apply {isAccessibilityHeading=true})
        confirmation.add(label("请手动输入下面这句",14f,color=muted),5)
        confirmation.add(label(TermsConsent.phrase,16f,true),4)
        val input=EditText(this).apply {
            hint="输入上方确认语"
            textSize=16f
            setTextColor(ink)
            setHintTextColor(muted)
            isSingleLine=true
            inputType=InputType.TYPE_CLASS_TEXT
            importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
            minimumHeight=dp(50)
            background=rounded(0xfff6f7f8.toInt(),12,0xffebecee.toInt())
            setPadding(dp(12),dp(9),dp(12),dp(9))
        }
        confirmation.add(input,9)
        val check=CheckBox(this).apply {
            text="我同意用户协议"
            textSize=15f
            minHeight=dp(48)
            buttonTintList=ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked),intArrayOf()),
                intArrayOf(blue,muted))
            setTextColor(ink)
        }
        confirmation.add(check,3)
        val accept=actionButton("同意并进入",true)
        confirmation.add(accept,8)
        content.add(confirmation,12)
        content.add(actionButton("暂不同意，退出",false).apply {setOnClickListener {finish()}},3)

        var readToEnd=state?.getBoolean("readToEnd")==true
        if(readToEnd){
            endMarker.visibility=View.GONE
            confirmation.visibility=View.VISIBLE
            check.isChecked=state?.getBoolean("termsChecked")==true
            input.setText(state?.getString("confirmationText").orEmpty())
        }
        fun update(){
            accept.isEnabled=TermsConsent.ready(readToEnd,check.isChecked,input.text.toString())
            accept.alpha=if(accept.isEnabled)1f else .42f
        }
        update()
        scroll.setOnScrollChangeListener { _,_,y,_,_ ->
            val bottom=content.top+document.bottom
            if(!readToEnd && y>0 && y+scroll.height-scroll.paddingBottom>=bottom){
                readToEnd=true
                endMarker.visibility=View.GONE
                confirmation.visibility=View.VISIBLE
                confirmation.alpha=0f
                confirmation.animate().alpha(1f).setDuration(180).setInterpolator(DecelerateInterpolator()).start()
                confirmation.announceForAccessibility("已读到末尾，可以填写确认语")
                update()
            }
        }
        scroll.addOnLayoutChangeListener { v,_,_,_,_,_,_,_,_ ->
            if(!readToEnd && v.height>0 && document.minimumHeight!=v.height){
                document.minimumHeight=v.height
            }
        }
        input.addTextChangedListener(object:TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int)=Unit
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int)=update()
            override fun afterTextChanged(s:Editable?)=Unit
        })
        check.setOnCheckedChangeListener { _,_->update() }
        accept.setOnClickListener {
            if(!TermsConsent.ready(readToEnd,check.isChecked,input.text.toString()))return@setOnClickListener
            if(TermsConsent.save(this)){
                setResult(RESULT_OK)
                finish()
            }else Toast.makeText(this,"无法保存协议记录，请重试。",Toast.LENGTH_LONG).show()
        }
        saveProgress={out ->
            out.putBoolean("readToEnd",readToEnd)
            out.putBoolean("termsChecked",check.isChecked)
            out.putString("confirmationText",input.text.toString())
            out.putInt("scrollY",scroll.scrollY)
        }
        setContentView(root)
        scroll.requestFocus()
        if(readToEnd)scroll.post{scroll.scrollTo(0,state?.getInt("scrollY") ?: 0)}
    }

    private var saveProgress:((Bundle)->Unit)?=null
    override fun onSaveInstanceState(out:Bundle){
        super.onSaveInstanceState(out)
        saveProgress?.invoke(out)
    }
}

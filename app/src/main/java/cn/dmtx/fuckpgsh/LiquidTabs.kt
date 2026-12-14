package cn.dmtx.fuckpgsh

import android.content.Context
import android.graphics.*
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

// The page and the bar share the same display list. No screenshot, readback
// or extra render of the view hierarchy is needed when scrolling.
internal class GlassScene(context: Context) : FrameLayout(context) {
    val scene = RenderNode("Page behind navigation")
    override fun dispatchDraw(canvas: Canvas) {
        if (!canvas.isHardwareAccelerated) {
            super.dispatchDraw(canvas)
            return
        }
        scene.setPosition(0, 0, width, height)
        val recording = scene.beginRecording()
        try {
            super.dispatchDraw(recording)
        } finally {
            scene.endRecording()
        }
        canvas.drawRenderNode(scene)
    }
}

// Coordinates for the optics are in dp. The page and sharp glyphs have
// independent samplers so a frosted backdrop doesn't blur the lettering.
private const val OPTICS = """
uniform shader page;
uniform shader glyphs;
uniform float density;
uniform float2 origin;
uniform float tab;
uniform float span;
uniform float lift;
uniform float speed;
uniform float shift;
uniform float offsetY;
layout(color) uniform half4 pageFill;

float capsule(float2 v, float w, float h) {
    return length(float2(max(0.,abs(v.x)-(w-h)),v.y))-h;
}
float2 normalAt(float2 v, float w, float h) {
    return normalize(float2(v.x-clamp(v.x,h-w,w-h),v.y+.0001));
}
float3 frost(float2 q) {
    // Off-layer refraction samples are transparent. Composite over the page fill.
    half4 backdrop = page.eval(q);
    float3 rgb = backdrop.rgb + float3(pageFill.rgb)*(1.-backdrop.a);
    float g = dot(rgb,float3(.213,.715,.072));
    return mix(mix(float3(g),rgb,1.36),float3(1.),.48);
}
float glyph(float2 v) {
    return glyphs.eval((origin+v*density)*2.).a;
}
half4 main(float2 p) {
    float2 v = (p-origin)/density - float2(shift,0.);
    float w = span*.5+4.;
    float rail = capsule(v,w,32.);
    float2 railN = normalAt(v,w,32.);
    float2 u = v - float2(tab,offsetY);
    float h = 28. + lift*(11. - abs(speed)*2.8);
    float a = max(h,span*.166667*(1.+lift*.26)+abs(speed)*7.);
    float sd = capsule(u,a,h);
    float inside = 1.-smoothstep(-.35,.35,sd);
    float base = 1.-smoothstep(-.35,.35,rail);
    float shadow = .085*exp(-max(0.,rail)/4.5);
    float lensShadow = lift*.12*exp(-max(0.,sd)/3.6);
    lensShadow *= 1.-smoothstep(38.,45.,abs(v.y));
    if (base+inside < .001) return half4(0.,0.,0.,max(shadow,lensShadow));
    float railBend = 9.*pow(clamp(1.+rail/15.,0.,1.),2.);
    float3 ground = frost(p-density*railN*railBend);
    float border = exp(-abs(rail+1.)*1.8);
    ground = mix(ground,float3(1.),border*.95);
    ground -= .033*exp(-abs(rail+2.6)*.8);
    float3 color = mix(ground,float3(.058,.063,.075),glyph(v))*(1.-lensShadow);
    if (inside > 0.) {
        float2 n = normalAt(u,a,h);
        float2 light = normalize(float2(-.58+speed*.8,-.88));
        float facing = dot(light,n);
        float rim = clamp(1.+sd/12.,0.,1.);
        // A circular cross-section keeps the middle flat and bends the last
        // few dp at the lip. The glyphs enlarge about their own centres.
        float bend = (1.-sqrt(max(0.,1.-rim*rim)))*lift;
        float2 refracted = v - n*(bend*10.);
        float stride = span/3.;
        float2 anchor = float2(clamp(floor(refracted.x/stride+.5),-1.,1.)*stride,0.);
        float2 samplePoint = anchor+(refracted-anchor)/(1.+lift*.18);
        float3 glass = frost(p-n*density*(bend*12.+railBend));
        glass = mix(ground*.913,glass,lift);
        float shade = exp(-abs(sd+5.)*.19);
        glass -= lift*shade*(.061+.072*max(facing,0.));
        float split = .68*lift*rim*rim;
        float3 mask = float3(glyph(samplePoint+split*n),glyph(samplePoint),glyph(samplePoint-split*n));
        color = mix(glass,float3(.065,.423,.983),mask);
        float spec = pow(abs(facing),4.)*exp(-abs(sd+1.2)*.88);
        float glint = .34*exp(-abs(sd+.55)*2.)+.92*spec;
        color = mix(color,float3(1.),clamp(lift*glint,0.,1.));
    }
    float alpha = max(inside,base);
    return half4(clamp(color,0.,1.)*alpha,alpha);
}"""

internal class LiquidTabs(context: Context) : FrameLayout(context), Choreographer.FrameCallback {
    lateinit var source: GlassScene
    var onSelect: (Int) -> Unit = {}
    private val labels = LinearLayout(context)
    private val density = resources.displayMetrics.density
    private val shader = RuntimeShader(OPTICS).apply {
        setFloatUniform("density",density)
        setColorUniform("pageFill",pageColor)
    }
    private val blur = RenderEffect.createBlurEffect(5f*density,5f*density,Shader.TileMode.CLAMP)
    private val clock = Choreographer.getInstance()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val step get() = labels.width.toFloat()/labels.childCount
    private var selected = 0
    private var finger = -1
    private var downX = 0f
    private var offset = 0f
    private var dragging = false
    private var firstFrame = true
    private var lastFrame = 0L
    private var scheduled = false
    private val x = Spring()
    private val lift = Spring()
    private val shift = Spring()
    private val tilt = Spring()
    private var atlas: Bitmap? = null

    init {
        // Space for the lens to expand past either end of the rail.
        addView(labels,LayoutParams(-1,-1).apply {
            leftMargin = context.dp(29)
            rightMargin = context.dp(29)
        })
    }

    fun addTab(item: View) {
        val index = labels.childCount
        item.isSelected = selected == index
        item.setOnClickListener { onSelect(index) }
        labels.addView(item,LinearLayout.LayoutParams(0,-1,1f))
    }

    override fun onMeasure(widthMeasureSpec: Int,heightMeasureSpec: Int) {
        val available = MeasureSpec.getSize(widthMeasureSpec)
        val rail = min((available*.78f).roundToInt(),context.dp(380))
        val total = min(available,rail+context.dp(50))
        super.onMeasure(MeasureSpec.makeMeasureSpec(total,MeasureSpec.EXACTLY),heightMeasureSpec)
    }

    override fun onSizeChanged(w: Int,h: Int,oldw: Int,oldh: Int) {
        super.onSizeChanged(w,h,oldw,oldh)
        atlas = if (w>0 && h>0) Bitmap.createBitmap(w*2,h*2,Bitmap.Config.ARGB_8888) else null
    }

    override fun onLayout(changed: Boolean,l: Int,t: Int,r: Int,b: Int) {
        super.onLayout(changed,l,t,r,b)
        if (!changed || labels.width==0) return
        // Cache only the static vector icons and text, at double resolution.
        val bitmap = atlas ?: return
        cacheGlyphs(bitmap)
        shader.setFloatUniform("origin",width*.5f,height*.5f)
        shader.setFloatUniform("span",labels.width/density)
        if (firstFrame) {
            x.value = selected.toFloat()
            x.target = x.value
            firstFrame = false
        }
        updateLens()
    }

    private fun cacheGlyphs(bitmap: Bitmap) {
        bitmap.eraseColor(Color.TRANSPARENT)
        val c = Canvas(bitmap)
        c.scale(2f,2f)
        c.translate(labels.left.toFloat(),0f)
        labels.draw(c)
        shader.setInputShader("glyphs",BitmapShader(bitmap,Shader.TileMode.DECAL,Shader.TileMode.DECAL).apply {
            filterMode = BitmapShader.FILTER_MODE_LINEAR
        })
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (!canvas.isHardwareAccelerated) {
            super.dispatchDraw(canvas)
            return
        }
        canvas.drawColor(pageColor)
        canvas.save()
        canvas.translate((source.left-left).toFloat(),(source.top-top).toFloat())
        if (source.scene.hasDisplayList()) canvas.drawRenderNode(source.scene)
        canvas.restore()
    }

    private fun updateLens() {
        if (firstFrame) return
        shader.setFloatUniform("tab",(x.value-1f)*step/density)
        val travel = min(1f,abs(x.velocity)/9f)
        shader.setFloatUniform("lift",maxOf(lift.value,.85f*travel).coerceIn(0f,1.05f))
        shader.setFloatUniform("speed",(x.velocity/12f).coerceIn(-1f,1f))
        shader.setFloatUniform("shift",shift.value)
        shader.setFloatUniform("offsetY",tilt.value)
        setRenderEffect(RenderEffect.createChainEffect(
            RenderEffect.createRuntimeShaderEffect(shader,"page"),blur))
    }

    private fun requestFrame() {
        if (!scheduled && isAttachedToWindow) {
            scheduled = true
            clock.postFrameCallback(this)
        }
    }

    override fun doFrame(frameTimeNanos: Long) {
        scheduled = false
        val dt = if (lastFrame==0L) 1f/120f else
            ((frameTimeNanos-lastFrame)/1e9f).coerceIn(.001f,.045f)
        lastFrame = frameTimeNanos
        val down = finger != -1
        val sliding = x.step(dt,if (down) 68f else 24f,if (down) .94f else .78f)
        val lifting = lift.step(dt,if (down) 35f else 21f,.77f)
        val moving = shift.step(dt,26f,.74f)
        val tilting = tilt.step(dt,32f,.8f)
        updateLens()
        if (sliding || lifting || moving || tilting) requestFrame() else lastFrame = 0L
    }

    fun select(index: Int) {
        if (index==selected) return
        selected = index
        for (i in 0 until labels.childCount) labels.getChildAt(i).isSelected = i==index
        if (finger == -1) {
            x.target = selected.toFloat()
            requestFrame()
        }
    }

    private fun indexAt(px: Float) = (px-labels.left)/step-.5f

    private fun release(commit: Boolean) {
        val index = x.target.roundToInt().coerceIn(0,labels.childCount-1)
        finger = -1
        dragging = false
        if (commit) labels.getChildAt(index).performClick()
        x.target = selected.toFloat()
        lift.target = 0f
        shift.target = 0f
        tilt.target = 0f
        requestFrame()
    }

    // Handle swipes and taps as one gesture. Each tab still has an independent
    // accessibility click action and reports its committed selection.
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            if (event.x < labels.left || event.x > labels.right ||
                abs(event.y-height*.5f) > 35f*density) return false
            finger = event.getPointerId(0)
            downX = event.x
            dragging = false
            val hit = indexAt(event.x)
            x.target = hit.roundToInt().coerceIn(0,labels.childCount-1).toFloat()
            offset = hit-x.target
            lift.target = 1f
            requestFrame()
            return true
        }
        if (finger == -1) return false
        val i = event.findPointerIndex(finger)
        if (i < 0 || event.actionMasked==MotionEvent.ACTION_CANCEL ||
            (event.actionMasked==MotionEvent.ACTION_POINTER_UP && i==event.actionIndex)) {
            release(false)
            return true
        }
        val px = event.getX(i)
        val dy = (event.getY(i)-height*.5f)/density
        if (abs(px-downX)>slop) dragging = true
        if (dragging) {
            val raw = indexAt(px)-offset
            x.target = raw.coerceIn(0f,labels.childCount-1f)
            shift.target = ((raw-x.target)*9f).coerceIn(-6f,6f)
            tilt.target = (dy*.12f).coerceIn(-3f,3f)
            requestFrame()
        }
        if (event.actionMasked==MotionEvent.ACTION_UP) release(abs(dy)<88f)
        return true
    }

    override fun onDetachedFromWindow() {
        clock.removeFrameCallback(this)
        scheduled = false
        lastFrame = 0L
        super.onDetachedFromWindow()
    }
}

// Small integration steps keep the same damping at 60, 90 and 120 Hz.
internal class Spring {
    var value = 0f
    var velocity = 0f
    var target = 0f

    fun step(elapsed: Float, frequency: Float, damping: Float): Boolean {
        var left = elapsed
        while (left > 0f) {
            val dt = min(1f/360f,left)
            val acceleration = frequency*frequency*(target-value)-2*damping*frequency*velocity
            velocity += acceleration*dt
            value += velocity*dt
            left -= dt
        }
        if (abs(target-value) > .0005f || abs(velocity) > .008f) return true
        value = target
        velocity = 0f
        return false
    }
}

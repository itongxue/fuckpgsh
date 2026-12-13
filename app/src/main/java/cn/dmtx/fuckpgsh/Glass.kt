package cn.dmtx.fuckpgsh

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.view.View
import kotlin.math.*

fun Context.dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()
val ink = 0xff112d50.toInt()
val muted = 0xff496480.toInt()
val blue = 0xff005fea.toInt()

// A shared procedural background is sampled again through the rounded lens edges.
private const val WATER = """
uniform float2 viewport;
uniform float2 origin;
uniform float2 size;
uniform float radius;
uniform float tint;
uniform float phase;
float3 water(float2 p) {
    float2 uv = p / viewport;
    float x = uv.x, y = uv.y;
    float3 ice = float3(.92,.968,1.);
    float3 col = mix(ice, float3(.61,.88,1.),smoothstep(.06,.55,y));
    col = mix(col, float3(.79,.81,1.), smoothstep(.38,1.,x+.23*cos(y*13.)));
    col = mix(col, float3(.90,.953,1.),smoothstep(.57,.94,y));
    float k = y - .44 + .055*sin(4.7*x-1.4+phase) + .032*x;
    col = mix(col,float3(.01,.59,.99),.44*exp(-abs(k)*13.));
    float w = y - .447 + .073*sin(x*3.9-2.15+phase) + .032*x;
    col += float3(.19,.125,.06)*exp(-abs(w)*111.);
    col += float3(.20,.14,.055)*exp(-abs(k)*98.);
    col += float3(.15,.11,.05)*exp(-abs(k+.024*sin(5.*x))*240.);
    col += float3(.17,.13,.07)*exp(-abs(w-.035*sin(4.1*x))*250.);
    col += float3(.035,.047,.05)*cos(16.*k);
    return min(col,float3(1.));
}
half4 main(float2 p) {
    if(radius < .5) return half4(water(p),1.);
    float2 v = p - size*.5;
    float2 q = abs(v) - size*.5 + radius;
    float d = radius - length(max(q,float2(0.))) - min(max(q.x,q.y),0.);
    float2 n = normalize(max(q,float2(.01))) * sign(v);
    float lip = exp(-max(0.,d)*15./radius);
    float2 s = origin + p - n*lip*radius*.82;
    float3 c = mix(water(s),float3(1.),tint);
    c += .16*max(0.,-n.y*.77-n.x*.44)*exp(-d*3./radius);
    c -= float3(.11,.075,.035)*lip;
    c += .22*exp(-abs(d-1.5)*.8);
    return half4(c,1.);
}"""

class Sea(ctx:Context): View(ctx) {
    private val fx = RuntimeShader(WATER)
    private val paint = Paint().apply { shader=fx }
    override fun onDraw(c:Canvas) {
        fx.setFloatUniform("viewport",width.toFloat(),height.toFloat())
        c.drawPaint(paint)
    }
}

class Lens(private val view: View, private val r:Int, private val tint: Float=.50f): Drawable() {
    private val fx=RuntimeShader(WATER)
    private val p=Paint(Paint.ANTI_ALIAS_FLAG).apply { shader=fx }
    private val pos=IntArray(2)
    override fun draw(c:Canvas) {
        view.getLocationInWindow(pos)
        val rect=RectF(bounds)
        val rad=min(view.context.dp(r).toFloat(),min(rect.width(),rect.height())/2)
        fx.setFloatUniform("viewport",view.rootView.width.toFloat(),view.rootView.height.toFloat())
        fx.setFloatUniform("size",rect.width(),rect.height())
        fx.setFloatUniform("origin",pos[0].toFloat(),pos[1].toFloat())
        fx.setFloatUniform("radius",rad)
        fx.setFloatUniform("tint",tint)
        c.drawRoundRect(rect,rad,rad,p)
    }
    override fun getOutline(outline:Outline) { outline.setRoundRect(bounds,view.context.dp(r).toFloat()) }
    override fun setAlpha(alpha:Int) { p.alpha=alpha }
    override fun setColorFilter(filter:ColorFilter?) { p.colorFilter=filter }
    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

// Glass droplet, caustics, suspended air bubbles and concentric surface ripples.
class Drop(ctx:Context): View(ctx) {
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private val shape=Path().apply {
        moveTo(0f,-97f)
        cubicTo(-9f,-75f,-64f,-28f,-64f,11f)
        cubicTo(-64f,96f,64f,96f,64f,11f)
        cubicTo(64f,-28f,9f,-75f,0f,-97f)
    }
    private fun grad(x:Float,y:Float,x2:Float,y2:Float,vararg cols: Long) =
        LinearGradient(x,y,x2,y2,cols.map{it.toInt()}.toIntArray(),null,Shader.TileMode.CLAMP)
    private fun orb(c:Canvas,x:Float,y:Float,r:Float) {
        p.shader=RadialGradient(x-r*.18f,y-r*.2f,r*1.26f,
            intArrayOf(0x00ffffff,0x35d9ffff,0x74558ef9,0xcaffffff.toInt(),0x800f72de.toInt()),
            floatArrayOf(0f,.48f,.77f,.92f,1f),Shader.TileMode.CLAMP)
        c.drawCircle(x,y,r,p)
        p.shader=null; p.color=0xeaffffff.toInt()
        c.drawCircle(x-r*.4f,y-r*.5f,r*.17f,p)
    }
    override fun onDraw(c:Canvas) {
        val scale=min(width/342f,height/246f)
        c.translate(width*.5f,height*.5f);c.scale(scale,scale)
        c.save();c.translate(0f,79f);c.scale(1f,.19f)
        p.shader=RadialGradient(0f,0f,113f,0x992465d9.toInt(),0x002998ff,Shader.TileMode.CLAMP)
        c.drawCircle(0f,0f,113f,p);c.restore()
        p.style=Paint.Style.STROKE
        for(i in 0..3) {
            val r=65f+i*32
            p.strokeWidth=2.6f-i*.4f
            p.shader=grad(-r,60f,r,89f,0x00ffffff,0xf4ffffff,0x514393f2,0xdfffffff,0x00ffffff)
            c.drawOval(-r,79-r*.19f,r,79+r*.19f,p)
        }
        p.style=Paint.Style.FILL
        orb(c,-113f,-23f,13f);orb(c,-92f,-48f,5f);orb(c,99f,24f,8f);orb(c,78f,-60f,17f)
        c.translate(0f,translationZ)
        p.shader=grad(-38f,-60f,36f,75f,0xc0ffffff,0x9032faff,0xc24bb7ff,0xff1553ed,0xff6befff)
        c.drawPath(shape,p)
        c.save();c.clipPath(shape)
        p.shader=RadialGradient(-13f,-5f,81f,intArrayOf(0x005ebbfc,0x2000ffff,0x9f1648cf.toInt(),0xd5edffff.toInt(),0x86015bea.toInt()),
            floatArrayOf(0f,.55f,.81f,.93f,1f),Shader.TileMode.CLAMP)
        c.drawPath(shape,p)
        val wave=Path().apply {
            moveTo(-87f,12f);cubicTo(-35f,46f,37f,-38f,80f,0f)
            lineTo(86f,90f);lineTo(-90f,90f);close()
        }
        p.shader=grad(0f,-14f,10f,74f,0x83ffffff,0xa602cbff,0xdf1369ff,0xff003ec2,0xff62eaff)
        c.drawPath(wave,p)
        p.style=Paint.Style.STROKE;p.strokeWidth=1.3f
        p.shader=grad(-60f,0f,67f,5f,0x55ffffff,0xffffffff,0x2affffff);c.drawPath(wave,p)
        p.style=Paint.Style.FILL
        p.shader=grad(-48f,-45f,30f,66f,0xffffffff,0xd3ffffff,0x00ffffff)
        c.drawPath(Path().apply{
            moveTo(-4f,-83f);cubicTo(-15f,-54f,-59f,-25f,-52f,14f)
            cubicTo(-35f,16f,-27f,-36f,-4f,-83f)
        },p)
        p.shader=grad(7f,28f,50f,61f,0x00ffffff,0x90f9ffff,0xddffffff)
        c.drawPath(Path().apply{
            moveTo(-48f,36f);cubicTo(-17f,72f,35f,64f,58f,4f)
            cubicTo(52f,70f,-11f,88f,-48f,36f)
        },p)
        orb(c,22f,11f,7f);orb(c,14f,24f,3f)
        c.restore()
        p.style=Paint.Style.STROKE;p.strokeWidth=2.3f
        p.shader=grad(-32f,-76f,32f,62f,0xffffffff,0x9affffff,0x8b0062ff,0xffffffff)
        c.drawPath(shape,p)
        p.style=Paint.Style.FILL
    }
}

class Glyph(ctx:Context, val kind:String, val color:Int):View(ctx) {
    private val p=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color=this@Glyph.color;style=Paint.Style.STROKE
        strokeWidth=1.85f;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND
    }
    override fun onDraw(c:Canvas) {
        c.scale(width/24f,height/24f)
        fun line(vararg f:Int) {
            val path=Path()
            for(i in f.indices step 2) if(i==0) path.moveTo(f[i].toFloat(), f[i+1].toFloat()) else path.lineTo(f[i].toFloat(), f[i+1].toFloat())
            c.drawPath(path,p)
        }
        when(kind) {
            "扫码" -> {
                for(i in 0..3){line(3,8,3,5,5,3,8,3);c.rotate(90f,12f,12f)}
                line(4,12,20,12)
            }
            "首页" -> line(3,10,12,3,21,10,21,20,15,20,15,14,9,14,9,20,3,20,3,10)
            "订单" -> { line(5,21,5,3,19,3,19,21,15,19,12,21,9,19,5,21);line(9,8,15,8);line(9,12,13,12) }
            "我的" -> {c.drawCircle(12f,8f,4.5f,p);c.drawArc(4f,15f,20f,27f,180f,180f,false,p)}
            "刷新" -> {c.drawArc(4f,4f,20f,20f,-35f,296f,false,p);line(9,1,12,4,9,7)}
            "收藏" -> c.drawPath(Path().apply {
                moveTo(12f,21f);cubicTo(9f,18f,2f,14f,2f,9f);cubicTo(2f,3f,9f,2f,12f,7f)
                cubicTo(15f,2f,22f,3f,22f,9f);cubicTo(22f,14f,15f,18f,12f,21f)
            },p)
            "设备" -> {line(4,7,4,6,8,3,12,5);line(9,10,16,3);line(12,11,13,12);line(16,8,18,10);line(8,15,10,17);line(13,18,15,20);line(17,14,19,16)}
            "更多" -> line(9,6,15,12,9,18)
            "返回" -> line(15,5,8,12,15,19)
            "关于" -> {c.drawCircle(12f,12f,9f,p);line(12,11,12,16);line(12,7,12,7)}
            "开源" -> {line(7,7,2,12,7,17);line(17,7,22,12,17,17);line(14,4,10,20)}
            "声明" -> {line(12,3,4,6,4,12,6,16,12,21,18,16,20,12,20,6,12,3);line(9,11,11,13,15,9)}
            "毕业" -> {line(2,9,12,4,22,9,12,14,2,9);line(6,12,6,17,12,20,18,17,18,12);line(22,9,22,15)}
            "关闭" -> {line(6,6,18,18);line(6,18,18,6)}
        }
    }
}

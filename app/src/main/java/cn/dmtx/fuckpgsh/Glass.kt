package cn.dmtx.fuckpgsh

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.view.View
import kotlin.math.*

fun Context.dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()
val ink = 0xff121315.toInt()
val muted = 0xff68696c.toInt()
val blue = 0xff2375ef.toInt()
val pageColor = 0xfff6f6f7.toInt()

// Rounded signed distance and surface normals give the transparent lip a
// shaded inner edge, directional specular reflections and a fine white rim.
private const val GLASS = """
uniform float2 size;
uniform float density;
uniform float4 tint;
half4 main(float2 p) {
    float r = min(size.x, size.y)*.5;
    float2 v = p - .5*size;
    float2 q = abs(v) - .5*size + r;
    float d = max(0.,r-length(max(q,float2(0.)))-min(max(q.x,q.y),0.))/density;
    float2 n = normalize(max(q,float2(.001))) * sign(v);
    float light = dot(n,float2(-.55,-.835));
    float edge = exp(-abs(d-.75)*1.55);
    float dip = exp(-abs(d-2.45)*.74);
    float glint = pow(abs(light),5.)*exp(-abs(d-4.)*.43);
    float f = clamp(edge*1.3 + glint*.85 + .25*exp(-d*.22),0.,1.);
    float3 base = tint.rgb - dip*(.095-.05*light) + .045*light*exp(-d*.18);
    float a = mix(tint.a,1.,f);
    return half4(clamp(mix(base,float3(1.),f),0.,1.)*a,a);
}"""

class Lens(view: View, color: Int = 0xb8ffffff.toInt()) : Drawable() {
    private val fx = RuntimeShader(GLASS).apply {
        setFloatUniform("density", view.resources.displayMetrics.density)
        setFloatUniform("tint", Color.red(color)/255f, Color.green(color)/255f,
            Color.blue(color)/255f, Color.alpha(color)/255f)
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = fx }
    private val rect = RectF()
    private var radius = 0f
    override fun onBoundsChange(bounds: Rect) {
        rect.set(bounds)
        radius = min(rect.width(), rect.height())/2
        fx.setFloatUniform("size", rect.width(), rect.height())
    }
    override fun draw(c: Canvas) {
        c.drawRoundRect(rect, radius, radius, paint)
    }
    override fun getOutline(outline: Outline) = outline.setRoundRect(bounds, radius)
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }
    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

fun View.glass(tint: Int = 0xb8ffffff.toInt(), depth: Int = 6) {
    background = Lens(this, tint)
    elevation = context.dp(depth).toFloat()
    outlineAmbientShadowColor = 0x69283d36
    outlineSpotShadowColor = 0x85233430.toInt()
}

class ShowerMark(ctx: Context) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xff63d574.toInt()
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 7.5f
    }
    private val head = Path().apply {
        moveTo(16f,49f)
        cubicTo(16f,15f,66f,15f,66f,49f)
        close()
        moveTo(41f,23.5f)
        cubicTo(41f,-8f,92f,-8f,101f,21f)
    }
    override fun onDraw(canvas: Canvas) {
        canvas.scale(width/100f,height/100f)
        canvas.rotate(25f,41f,49f)
        canvas.drawPath(head,paint)
        for (i in -1..1) {
            canvas.drawLine(41f+14*i,61f,41f+15*i,67f,paint)
            canvas.drawLine(41f+17*i,80f,41f+18*i,86f,paint)
        }
    }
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
            "主页" -> {
                p.style=Paint.Style.FILL_AND_STROKE
                line(3,10,12,3,21,10,21,20,15,20,15,14,9,14,9,20,3,20,3,10)
            }
            "个人" -> {
                p.style=Paint.Style.FILL
                c.drawCircle(12f,7f,5.2f,p)
                c.drawRoundRect(2.5f,13.5f,21.5f,22f,4f,4f,p)
            }
            "订单" -> { line(5,21,5,3,19,3,19,21,15,19,12,21,9,19,5,21);line(9,8,15,8);line(9,12,13,12) }
            "我的" -> {c.drawCircle(12f,8f,4.5f,p);c.drawArc(4f,15f,20f,27f,180f,180f,false,p)}
            "刷新" -> {
                repeat(2){ c.drawArc(3f,3f,21f,21f,193f,140f,false,p);line(16,8,21,8,21,3);c.rotate(180f,12f,12f) }
            }
            "星标" -> line(12,2,15,8,22,9,17,14,18,21,12,18,6,21,7,14,2,9,9,8,12,2)
            "相册" -> {
                c.drawRoundRect(2.5f,4f,21.5f,20f,3f,3f,p)
                c.drawCircle(8f,9f,1.6f,p)
                line(4,18,9,13,12,16,17,11,21,15)
            }
            "收藏" -> c.drawPath(Path().apply {
                moveTo(12f,21f);cubicTo(9f,18f,2f,14f,2f,9f);cubicTo(2f,3f,9f,2f,12f,7f)
                cubicTo(15f,2f,22f,3f,22f,9f);cubicTo(22f,14f,15f,18f,12f,21f)
            },p)
            "设备" -> {
                c.drawArc(4f,5f,20f,21f,180f,180f,false,p)
                line(3,13,21,13);line(12,3,12,5)
                for(x in 6..18 step 6){line(x,16,x,17);line(x,20,x,21)}
            }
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

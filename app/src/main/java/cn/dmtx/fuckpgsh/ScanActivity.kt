package cn.dmtx.fuckpgsh

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.*
import android.content.pm.PackageManager
import android.graphics.*
import android.hardware.camera2.*
import android.hardware.camera2.params.*
import android.media.ImageReader
import android.os.*
import android.provider.MediaStore
import android.view.*
import android.widget.*
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.*

class ScanActivity:Activity(),TextureView.SurfaceTextureListener {
    private val worker=Executors.newSingleThreadExecutor()
    private val decoding=AtomicBoolean()
    private lateinit var preview:TextureView
    private lateinit var status:TextView
    private var device:CameraDevice?=null
    private var capture:CameraCaptureSession?=null
    private var images:ImageReader?=null
    private var cameraSurface:Surface?=null
    private var active=false
    private var generation=0
    private var opening=false
    private var last=0L
    
    private var accepted=false

    override fun onCreate(s:Bundle?){
        super.onCreate(s)
        val root=FrameLayout(this)
        root.setBackgroundColor(0xff081828.toInt())
        preview=TextureView(this)
        root.addView(preview)
        preview.surfaceTextureListener=this
        root.addView(object:View(this){
            private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(c:Canvas) {
                val r=min(width*.36f,height*.29f)
                val frame=RectF(width*.5f-r,height*.48f-r,width*.5f+r,height*.48f+r)
                val rad=dp(32).toFloat()
                val path=Path().apply{addRoundRect(frame,rad,rad,Path.Direction.CW)}
                c.save();c.clipOutPath(path);c.drawColor(0x88041327.toInt());c.restore()
                paint.color=0xe8b9faff.toInt();paint.style=Paint.Style.STROKE;paint.strokeWidth=dp(2).toFloat()
                c.drawPath(path,paint)
                paint.strokeWidth=dp(1).toFloat()
                c.drawLine(frame.left+dp(10),frame.centerY(),frame.right-dp(10),frame.centerY(),paint)
            }
        })
        fun label(s:String)=TextView(this).apply{
            text=s;textSize=17f;setTextColor(Color.WHITE);gravity=Gravity.CENTER
            setPadding(dp(16),dp(8),dp(16),dp(8))
        }
        fun button(s:String,g:Int,click:()->Unit){
            val b=label(s)
            b.background=android.graphics.drawable.GradientDrawable().apply {setColor(0x55a5c8ef);cornerRadius=dp(30).toFloat()}
            b.setOnClickListener{click()}
            root.addView(b,FrameLayout.LayoutParams(-2,dp(53),g).apply{setMargins(dp(18),dp(55),dp(18),dp(47))})
        }
        button("返回",Gravity.TOP or Gravity.START){finish()}
        button("从相册识别",Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL){
            startActivityForResult(Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*"),22)
        }
        status=label("将设备二维码放入框内")
        root.addView(status,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM).apply {bottomMargin=dp(114)})
        setContentView(root)
        if(!allowed()) {
            status.text="开启相机权限即可扫码，也可以从相册识别"
            
            requestPermissions(arrayOf(Manifest.permission.CAMERA),1)
        }
    }
    private fun allowed()=checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED
    override fun onResume(){super.onResume();active=true;open()}
    override fun onPause(){active=false;stop();super.onPause()}
    override fun onDestroy(){worker.shutdownNow();super.onDestroy()}
    override fun onSurfaceTextureAvailable(t:SurfaceTexture,w:Int,h:Int){open()}
    override fun onSurfaceTextureUpdated(t:SurfaceTexture){}
    override fun onSurfaceTextureSizeChanged(t:SurfaceTexture,w:Int,h:Int){stop();open()}
    override fun onSurfaceTextureDestroyed(t:SurfaceTexture):Boolean{stop();return true}
    @Deprecated("Platform permission callback")
    override fun onRequestPermissionsResult(id:Int,p:Array<out String>,g:IntArray){
        super.onRequestPermissionsResult(id,p,g)
        if(allowed()){status.text="将设备二维码放入框内";open()}
    }
    private fun stop(){
        generation++;opening=false
        capture?.close();capture=null
        device?.close();device=null
        images?.close();images=null
        cameraSurface?.release();cameraSurface=null
    }
    private fun fail(){stop();status.text="相机暂不可用，请从相册识别"}
    @SuppressLint("MissingPermission")
    private fun open(){
        if(!active || opening || !allowed() || !preview.isAvailable || accepted)return
        val tex=preview.surfaceTexture ?: return
        val gen=++generation
        opening=true
        try {
            val cm=getSystemService(CameraManager::class.java)
            val id=cm.cameraIdList.first{cm.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING)==CameraCharacteristics.LENS_FACING_BACK}
            val cfg=cm.getCameraCharacteristics(id)
            val map=cfg.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)!!
            val sizes=map.getOutputSizes(ImageFormat.YUV_420_888).toSet()
            val frame=map.getOutputSizes(SurfaceTexture::class.java).filter { it in sizes }.minBy { abs(it.width-1280)+abs(it.height-720) }
            val w=frame.width;val h=frame.height
            tex.setDefaultBufferSize(w,h)
            val rot=preview.display.rotation
            val portrait=((cfg.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90)-rot*90)%180!=0
            val ratio=if(portrait) h.toFloat()/w else w.toFloat()/h
            val aspect=preview.width.toFloat()/preview.height
            val midX=preview.width/2f;val midY=preview.height/2f
            preview.setTransform(Matrix().apply {
                if(rot==1 || rot==3) {
                    setScale(preview.height.toFloat()/preview.width,preview.width.toFloat()/preview.height,midX,midY)
                }
                postRotate(-90f*rot,midX,midY)
                postScale(max(1f,ratio/aspect),max(1f,aspect/ratio),midX,midY)
            })
            val visible=Surface(tex);cameraSurface=visible
            val reader=ImageReader.newInstance(w,h,ImageFormat.YUV_420_888,3);images=reader
            reader.setOnImageAvailableListener({ src ->
                if(gen!=generation)return@setOnImageAvailableListener
                src.acquireLatestImage()?.use { image ->
                    val t=SystemClock.elapsedRealtime()
                    if(t-last<360 || !decoding.compareAndSet(false,true))return@use
                    last=t
                    val plane=image.planes[0]
                    val stride=plane.rowStride
                    val raw=ByteArray(plane.buffer.remaining())
                    plane.buffer.get(raw)
                    worker.execute {
                        val hit=runCatching{Codes.read(raw,w,h,stride)}.getOrNull()
                        decoding.set(false)
                        if(hit!=null)runOnUiThread{if(generation==gen && active)read(hit)}
                    }
                }
            },Handler(mainLooper))
            cm.openCamera(id,mainExecutor,object:CameraDevice.StateCallback(){
                override fun onOpened(cam:CameraDevice){
                    if(!active || generation!=gen){cam.close();return}
                    device=cam
                    try{
                        val callback=object:CameraCaptureSession.StateCallback(){
                            override fun onConfigured(session:CameraCaptureSession){
                                if(generation!=gen){session.close();return}
                                capture=session
                                try {
                                    val req=cam.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
                                    req.addTarget(visible);req.addTarget(reader.surface)
                                    val modes=cfg.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
                                    if(modes?.contains(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)==true)
                                        req.set(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                                    session.setRepeatingRequest(req.build(),null,null)
                                } catch(_:Exception){fail()}
                            }
                            override fun onConfigureFailed(session:CameraCaptureSession){if(generation==gen)fail()}
                        }
                        cam.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR,
                            listOf(OutputConfiguration(visible),OutputConfiguration(reader.surface)), mainExecutor,callback))
                    } catch(_:Exception){fail()}
                }
                override fun onError(cam:CameraDevice,code:Int){cam.close();if(generation==gen)fail()}
                override fun onDisconnected(cam:CameraDevice){cam.close();if(generation==gen)fail()}
            })
        } catch(_:Exception){fail()}
    }
    @Deprecated("Platform result callback")
    override fun onActivityResult(code:Int,result:Int,intent:Intent?){
        super.onActivityResult(code,result,intent)
        val uri=intent?.data ?: return
        if(result!=RESULT_OK || code!=22)return
        status.text="正在本机识别…"
        worker.execute {
            val hit=runCatching {
                val bmp=ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver,uri)){ decoder,info,_ ->
                    decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
                    val longest=max(info.size.width,info.size.height)
                    if(longest>2100) decoder.setTargetSize(info.size.width*2100/longest,info.size.height*2100/longest)
                }
                val w=bmp.width;val h=bmp.height
                val px=IntArray(w*h)
                bmp.getPixels(px,0,w,0,0,w,h);bmp.recycle()
                val y=ByteArray(px.size){
                    val c=px[it]
                    (((c shr 16 and 255)*77+(c shr 8 and 255)*150+(c and 255)*29) shr 8).toByte()
                }
                Codes.read(y,w,h,w)
            }.getOrNull()
            runOnUiThread{if(!isDestroyed)read(hit)}
        }
    }
    private fun read(raw:String?){
        if(accepted)return
        val sn=raw?.let{Codes.serial(it)}
        if(sn==null){
            status.text=if(raw==null)"未识别到二维码，请换一张清晰照片" else "请扫描胖乖生活设备的 SN 码"
            return
        }
        accepted=true
        setResult(RESULT_OK,Intent().putExtra("sn",sn))
        finish()
    }
}


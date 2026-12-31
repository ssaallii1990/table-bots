package com.tablebots

import android.Manifest
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.SoundPool
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Session
import com.google.ar.core.exceptions.UnavailableException
import com.tablebots.core.Sfx
import com.tablebots.core.Snd
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread

class MainActivity : ComponentActivity() {
    private lateinit var surface: GLSurfaceView
    private lateinit var renderer: ArRenderer
    private lateinit var hud: Hud
    private var session: Session? = null
    private var installAsked = false
    private var cameraRefused = false
    private val pool = SoundPool.Builder().setMaxStreams(6).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build()).build()
    private val sounds = IntArray(Snd.entries.size)

    private val askCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        cameraRefused = !ok
        if (!ok) hud.problem = "The robots need the camera to see your room. Turn it on in the phone's settings for Table Bots."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        renderer = ArRenderer({ rotation() }) { s -> pool.play(sounds[s.ordinal], 1f, 1f, 1, 0, 1f) }
        surface = GLSurfaceView(this).apply {
            preserveEGLContextOnPause = true
            setEGLContextClientVersion(3)
            setEGLConfigChooser(DepthConfigChooser())
            setRenderer(renderer)
        }
        hud = Hud(this, renderer) { job -> surface.queueEvent(job) }
        // Turns freely in the menu, then holds still, so leaning over a table does not flip the game.
        hud.onTurn = { t -> requestedOrientation = when (t) { Turn.FREE -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR; Turn.WIDE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE; Turn.TALL -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT } }
        renderer.onFrame = { hud.postInvalidateOnAnimation() }
        setContentView(FrameLayout(this).apply { addView(surface); addView(hud) })
        WindowInsetsControllerCompat(window, hud).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        thread { loadSounds() }
    }

    @Suppress("DEPRECATION")
    private fun rotation() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) display?.rotation ?: 0 else windowManager.defaultDisplay.rotation

    private fun loadSounds() {
        for (s in Snd.entries) {
            val pcm = Sfx.make(s); val f = File(cacheDir, "$s.wav")
            val b = ByteBuffer.allocate(44 + pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            b.put("RIFF".toByteArray()).putInt(36 + pcm.size * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
                .putInt(Sfx.RATE).putInt(Sfx.RATE * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(pcm.size * 2)
            pcm.forEach { b.putShort(it) }
            f.writeBytes(b.array()); sounds[s.ordinal] = pool.load(f.path, 1)
        }
    }

    override fun onResume() {
        super.onResume()
        surface.onResume() // random lands need no camera, so drawing always runs
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            if (!cameraRefused) askCamera.launch(Manifest.permission.CAMERA)
            return
        }
        hud.problem = null
        if (session == null && !createSession()) return
        try { session?.resume(); renderer.session = session } catch (e: Exception) { hud.problem = "The camera did not start. Close other camera apps and try again."; Log.e(TAG, "resume", e) }
    }

    override fun onPause() { super.onPause(); surface.onPause(); renderer.session = null; session?.pause() }

    override fun onDestroy() { super.onDestroy(); renderer.session = null; session?.close(); session = null; pool.release() }

    private fun createSession(): Boolean {
        try {
            if (ArCoreApk.getInstance().requestInstall(this, !installAsked) == ArCoreApk.InstallStatus.INSTALL_REQUESTED) { installAsked = true; return false }
            val s = Session(this)
            s.configure(Config(s).apply {
                updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                focusMode = Config.FocusMode.AUTO
                planeFindingMode = Config.PlaneFindingMode.HORIZONTAL
                lightEstimationMode = Config.LightEstimationMode.DISABLED
                if (s.isDepthModeSupported(Config.DepthMode.AUTOMATIC)) { depthMode = Config.DepthMode.AUTOMATIC; renderer.hasDepth = true }
            })
            session = s
            return true
        } catch (e: UnavailableException) {
            hud.problem = "This phone needs Google Play Services for AR, and it is not available."; Log.e(TAG, "ARCore", e)
        } catch (e: Exception) {
            hud.problem = "AR did not start: ${e.message}"; Log.e(TAG, "session", e)
        }
        return false
    }

    private companion object { const val TAG = "TableBots" }
}

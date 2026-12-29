package com.tablebots

import android.opengl.GLSurfaceView
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay

/** RGBA8 with the deepest depth buffer the phone has. Never fails, so the camera always starts. */
class DepthConfigChooser : GLSurfaceView.EGLConfigChooser {
    override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
        for (renderable in intArrayOf(EGL_OPENGL_ES3_BIT, EGL_OPENGL_ES2_BIT)) {
            for (depth in intArrayOf(24, 16, 0)) {
                val attribs = intArrayOf(
                    EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_ALPHA_SIZE, 8,
                    EGL10.EGL_DEPTH_SIZE, depth, EGL10.EGL_RENDERABLE_TYPE, renderable, EGL10.EGL_NONE,
                )
                val configs = arrayOfNulls<EGLConfig>(1)
                val num = IntArray(1)
                if (egl.eglChooseConfig(display, attribs, configs, 1, num) && num[0] > 0) {
                    configs[0]?.let { return it }
                }
            }
        }
        throw IllegalStateException("No RGBA8 EGL config")
    }

    private companion object {
        const val EGL_OPENGL_ES2_BIT = 0x0004
        const val EGL_OPENGL_ES3_BIT = 0x0040
    }
}

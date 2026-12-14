package com.atmos.engine.engine

import android.opengl.EGL14.*
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.view.Surface

internal class EglWindow(surface: Surface) {
    private var display: EGLDisplay = EGL_NO_DISPLAY
    private var context: EGLContext = EGL_NO_CONTEXT
    private var window: EGLSurface = EGL_NO_SURFACE

    init {
        try {
            display = acquireDisplay()
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            val attributes = intArrayOf(EGL_RENDERABLE_TYPE, 0x0040, EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
                EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_NONE)
            check(eglChooseConfig(display, attributes, 0, configs, 0, configs.size, count, 0) && count[0] > 0) { failure("eglChooseConfig") }
            context = eglCreateContext(display, configs[0], EGL_NO_CONTEXT, intArrayOf(EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE), 0)
            check(context != EGL_NO_CONTEXT) { failure("eglCreateContext") }
            window = eglCreateWindowSurface(display, configs[0], surface, intArrayOf(EGL_NONE), 0)
            check(window != EGL_NO_SURFACE && eglMakeCurrent(display, window, window, context)) { failure("eglMakeCurrent") }
            eglSwapInterval(display, 1)
        } catch (error: Throwable) {
            close()
            throw error
        }
    }

    fun swap() = if (eglSwapBuffers(display, window)) EGL_SUCCESS else eglGetError()

    fun close() {
        if (display == EGL_NO_DISPLAY) return
        eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)
        if (window != EGL_NO_SURFACE) eglDestroySurface(display, window)
        if (context != EGL_NO_CONTEXT) eglDestroyContext(display, context)
        eglReleaseThread()
        releaseDisplay(display)
        display = EGL_NO_DISPLAY
    }

    private fun failure(operation: String) = "$operation: EGL 0x${eglGetError().toString(16)}"

    private companion object {
        var references = 0

        @Synchronized fun acquireDisplay(): EGLDisplay {
            val display = eglGetDisplay(EGL_DEFAULT_DISPLAY)
            check(display != EGL_NO_DISPLAY && (references > 0 || eglInitialize(display, null, 0, null, 0))) {
                "eglInitialize: EGL 0x${eglGetError().toString(16)}"
            }
            references++
            return display
        }

        @Synchronized fun releaseDisplay(display: EGLDisplay) {
            if (--references == 0) eglTerminate(display)
        }
    }
}

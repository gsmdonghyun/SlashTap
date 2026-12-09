package com.gsmdonghyun.slashtap

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.view.Display

private const val OFF_MS = 80L      // 이 시간 이상 꺼지면 다음 불빛은 새 불빛
private const val REPEAT_MS = 250L  // 계속 켜져 있을 때 누르는 간격
private const val THRESHOLD = 40  // 색 변화 기준 (R, G, B 중 가장 큰 차이, 0~255)

class CaptureService : Service() {
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private val handler = Handler(Looper.getMainLooper())

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (i == null || projection != null) return START_NOT_STICKY
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("c", "capture", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "c").setContentTitle("SlashTap 실행 중")
            .setSmallIcon(android.R.drawable.ic_menu_view).build()
        startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        @Suppress("DEPRECATION")
        val data = i.getParcelableExtra<Intent>("data") ?: return START_NOT_STICKY
        projection = getSystemService(MediaProjectionManager::class.java).getMediaProjection(i.getIntExtra("code", 0), data)
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, handler)
        setup()
        return START_NOT_STICKY
    }

    private fun setup() {
        val size = Point()
        @Suppress("DEPRECATION")
        getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).getRealSize(size)
        val old = reader
        val r = ImageReader.newInstance(size.x, size.y, PixelFormat.RGBA_8888, 2)
        reader = r
        r.setOnImageAvailableListener({ source ->
            source.acquireLatestImage()?.use { img ->
                if (!ClickService.running || img.width != 1080 || img.height != 2400) return@use
                val plane = img.planes[0]
                val diff = IntArray(2)
                for (side in 0..1) {
                    val (x, y) = ClickService.watch[side]
                    val sum = IntArray(3)
                    for (dy in -3..3) for (dx in -3..3) {
                        val p = (y + dy) * plane.rowStride + (x + dx) * plane.pixelStride
                        for (c in 0..2) sum[c] += plane.buffer.get(p + c).toInt() and 0xFF
                    }
                    val now = IntArray(3) { sum[it] / 49 }
                    val base = ClickService.base[side] ?: now.also { ClickService.base[side] = it }
                    diff[side] = (0..2).maxOf { kotlin.math.abs(now[it] - base[it]) }
                }
                val time = SystemClock.elapsedRealtime()
                val due = mutableListOf<Int>()
                for (side in 0..1) {
                    val since = ClickService.offSince[side]
                    if (since != 0L && time - since >= OFF_MS) ClickService.lit[side] = false
                    if (diff[side] < THRESHOLD / 2) {
                        if (since == 0L) ClickService.offSince[side] = time
                    } else {
                        ClickService.offSince[side] = 0L
                        if (diff[side] > THRESHOLD && !ClickService.lit[side]) {
                            ClickService.lit[side] = true
                            ClickService.nextTap[side] = time  // 켜지는 즉시 누름
                        }
                        if (ClickService.lit[side] && time >= ClickService.nextTap[side]) due.add(side)
                    }
                }
                // 진행 중인 터치가 취소되지 않도록 끝난 뒤에 다음 터치
                if (due.isNotEmpty() && time >= ClickService.busyUntil) {
                    for (side in due) ClickService.nextTap[side] = time + REPEAT_MS
                    ClickService.busyUntil = time + 25L * due.size + 5L
                    ClickService.instance?.tap(due)
                }
            }
        }, handler)
        val d = display
        if (d == null) {
            display = projection?.createVirtualDisplay("blink", size.x, size.y, resources.displayMetrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, handler)
        } else {
            d.resize(size.x, size.y, resources.displayMetrics.densityDpi)
            d.surface = r.surface
        }
        old?.close()
    }

    override fun onConfigurationChanged(c: Configuration) { if (display != null) setup() }

    override fun onDestroy() {
        ClickService.running = false
        display?.release(); reader?.close(); projection?.stop()
    }
}

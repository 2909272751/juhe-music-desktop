package com.wxmusic.desktop

import com.wxmusic.app.WxApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.awt.AWTException
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.Image
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.RenderingHints
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import javax.swing.SwingUtilities

/**
 * Windows 系统托盘图标（AWT SystemTray）：
 * - 同款 Android 应用图标（resources/icon/icon-32.png；缺失时用程序化绘制的音符图标兜底）
 * - 悬停提示显示当前歌曲；菜单：显示主窗口 / 播放·暂停 / 上一首 / 下一首 / 退出
 * - 双击托盘图标恢复主窗口；主窗口「关闭时最小化到托盘」由设置项控制（Main.kt）
 */
class TrayManager(
    private val app: WxApp,
    private val onShowWindow: () -> Unit,
    private val onExit: () -> Unit
) {
    private var trayIcon: TrayIcon? = null
    private var playPauseItem: MenuItem? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var updateJob: Job? = null
    @Volatile var available: Boolean = false
        private set

    fun start() {
        if (!SystemTray.isSupported()) {
            System.err.println("[Tray] SystemTray unsupported")
            return
        }
        SwingUtilities.invokeLater {
            runCatching {
                val image = loadTrayImage()
                val menu = PopupMenu()
                menu.font = Font("Microsoft YaHei UI", Font.PLAIN, 12)
                val show = MenuItem("显示主窗口")
                show.addActionListener { onShowWindow() }
                val playPause = MenuItem("播放")
                playPause.addActionListener {
                    if (app.playback.isPlaying.value) app.playback.pause() else app.playback.play()
                }
                val prev = MenuItem("上一首")
                prev.addActionListener { app.playback.previous(restartIfLong = false) }
                val next = MenuItem("下一首")
                next.addActionListener { app.playback.next() }
                val exit = MenuItem("退出聚合音乐")
                exit.addActionListener { onExit() }
                menu.add(show)
                menu.addSeparator()
                menu.add(playPause)
                menu.add(prev)
                menu.add(next)
                menu.addSeparator()
                menu.add(exit)
                val icon = TrayIcon(image, "聚合音乐", menu)
                icon.isImageAutoSize = true
                icon.addActionListener { onShowWindow() }   // Windows：双击托盘图标
                SystemTray.getSystemTray().add(icon)
                trayIcon = icon
                playPauseItem = playPause
                available = true
                System.err.println("[Tray] icon added, trayIcons=" + SystemTray.getSystemTray().trayIcons.size)
                updateJob = scope.launch {
                    while (isActive) {
                        runCatching { refreshTooltip() }
                        delay(1500)
                    }
                }
            }.onFailure { System.err.println("[Tray] start failed: $it") }
        }
    }

    private fun refreshTooltip() {
        val icon = trayIcon ?: return
        val song = app.playback.current.value
        val playing = app.playback.isPlaying.value
        val tip = when {
            song == null -> "聚合音乐"
            else -> "聚合音乐 · ${song.title} - ${song.artist}" + if (playing) "（播放中）" else "（已暂停）"
        }.take(120)
        SwingUtilities.invokeLater {
            runCatching {
                icon.toolTip = tip
                playPauseItem?.label = if (playing) "暂停" else "播放"
            }
        }
    }

    fun shutdown() {
        updateJob?.cancel()
        SwingUtilities.invokeLater {
            runCatching { trayIcon?.let { SystemTray.getSystemTray().remove(it) } }
            trayIcon = null
        }
    }

    /** 应用图标（与手机端 adaptive icon 同款）：优先 classpath:/icon/icon-32.png */
    private fun loadTrayImage(): Image {
        runCatching {
            val stream = javaClass.classLoader?.getResourceAsStream("icon/icon-32.png")
            if (stream != null) {
                stream.use { return ImageIO.read(it) ?: error("decode failed") }
            }
        }
        return drawFallbackIcon()
    }

    /** 兜底：深蓝渐变底 + 白色双音符（与 adaptive icon 同风格，不依赖资源文件） */
    private fun drawFallbackIcon(): Image {
        val size = 32
        val img = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val g: Graphics2D = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        val bg = java.awt.GradientPaint(0f, 0f, Color(0x2A, 0x21, 0x70), size.toFloat(), size.toFloat(), Color(0x0F, 0x23, 0x50))
        g.paint = bg
        g.fillRoundRect(0, 0, size, size, 9, 9)
        g.color = Color.WHITE
        // 简化双音符：两个椭圆符头 + 符干 + 符杠
        g.fillOval(6, 20, 8, 6)
        g.fillOval(15, 17, 8, 6)
        g.fillRect(12, 7, 2, 15)
        g.fillRect(21, 4, 2, 15)
        g.fillPolygon(intArrayOf(12, 23, 23, 12), intArrayOf(7, 4, 8, 11), 4)
        g.dispose()
        return img
    }
}

package com.wxmusic.desktop

import com.wxmusic.app.WxApp
import java.io.File

/**
 * QQ 登录（粘贴 Cookie 路径）离线验证：
 * 1) 剪贴板读取（AWT）可用
 * 2) 伪造 Cookie 能被识别/拒绝，并给出可见错误文案（QqLoginDialog 用它显示红字）
 * 3) 合法格式 Cookie 保存后能读出、导出、加密落盘（qq_account.json 不含明文 key），退出后清除
 */
object QqCookieTest {
    @JvmStatic
    fun main(args: Array<String>) {
        val home = File("build/qq-home-test").apply { deleteRecursively(); mkdirs() }
        System.setProperty("wxmusic.home", home.absolutePath)
        var pass = true
        fun expect(name: String, cond: Boolean, extra: String = "") {
            println((if (cond) "  PASS " else "  FAIL ") + name + (if (extra.isNotBlank()) " · $extra" else ""))
            if (!cond) pass = false
        }

        // 1) 剪贴板
        val clipOk = runCatching {
            java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection("uin=o123; qqmusic_key=Q_H_L_x"), null)
            readClipboardText()
        }.getOrDefault("")
        expect("剪贴板读写可用", clipOk.contains("qqmusic_key"), "len=${clipOk.length}")

        val app = WxApp()
        // 2) 伪造 Cookie
        val bad = app.qqAccount.importCookie("hello world, not a cookie")
        expect("无效 Cookie 返回可读错误", bad != null && bad.contains("uin"), bad.orEmpty().take(40))
        expect("无效 Cookie 不产生登录态", !app.qqAccount.isLoggedIn)

        // 3) 合法格式 Cookie
        val cookie = "uin=o0001234567; qqmusic_key=Q_H_L_0000000000_testonly; qm_keyst=abc; p_skey=xyz"
        val err = app.qqAccount.importCookie(cookie)
        expect("合法格式 Cookie 导入成功", err == null, err.orEmpty())
        expect("登录态置位", app.qqAccount.isLoggedIn)
        val exported = app.qqAccount.exportCookie().orEmpty()
        expect("导出 Cookie 含 uin 与 key", exported.contains("uin") && exported.contains("qqmusic_key"), exported.take(60))
        val file = File(home, "qq_account.json")
        val raw = if (file.exists()) file.readText() else ""
        expect("凭据加密落盘（无明文 key）", raw.isNotBlank() && !raw.contains("testonly"), "bytes=${raw.length}")
        app.qqAccount.logout()
        expect("退出登录清除登录态", !app.qqAccount.isLoggedIn)

        app.shutdown()
        println(if (pass) "QQ COOKIE TEST PASS" else "QQ COOKIE TEST FAIL")
        Runtime.getRuntime().halt(if (pass) 0 else 1)
    }
}

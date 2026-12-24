package com.wxmusic.desktop

import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection

/** 桌面端版本与标识 */
object AppInfo {
    const val VERSION = "0.3.0"
    const val APP_ID = "com.wxmusic.desktop"
    const val VERSION_CODE = 4
}

/** 系统剪贴板读写（AWT） */
fun readClipboardText(): String = runCatching {
    val c = Toolkit.getDefaultToolkit().systemClipboard
    if (c.isDataFlavorAvailable(DataFlavor.stringFlavor)) c.getData(DataFlavor.stringFlavor) as? String ?: "" else ""
}.getOrDefault("")

fun writeClipboardText(text: String) {
    runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) }
}

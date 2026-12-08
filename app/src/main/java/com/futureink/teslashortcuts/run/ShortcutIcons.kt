package com.futureink.teslashortcuts.run

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Icon
import com.futureink.teslashortcuts.data.Shortcut

object ShortcutIcons {
    /** Draws the shortcut's emoji on a colored circle. */
    fun bitmap(shortcut: Shortcut, size: Int = 192, circle: Boolean = true): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = shortcut.color.toInt()
        if (circle) canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        else canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size * 0.48f; textAlign = Paint.Align.CENTER }
        val y = size / 2f - (text.descent() + text.ascent()) / 2f
        canvas.drawText(shortcut.emoji, size / 2f, y, text)
        return bmp
    }

    private fun info(context: Context, shortcut: Shortcut): ShortcutInfo {
        val intent = Intent(context, RunShortcutActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .putExtra(RunService.EXTRA_SHORTCUT_ID, shortcut.id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        return ShortcutInfo.Builder(context, shortcut.id)
            .setShortLabel(shortcut.name.take(24).ifBlank { "Shortcut" })
            .setLongLabel(shortcut.name.ifBlank { "Shortcut" })
            .setIcon(Icon.createWithAdaptiveBitmap(bitmap(shortcut, 216, circle = false)))
            .setIntent(intent)
            .build()
    }

    /** Asks the launcher to place a one-tap icon for [shortcut] on the home screen. */
    fun requestPin(context: Context, shortcut: Shortcut): Boolean {
        val sm = context.getSystemService(ShortcutManager::class.java)
        if (!sm.isRequestPinShortcutSupported) return false
        return sm.requestPinShortcut(info(context, shortcut), null)
    }

    /** Keeps pinned icons and the long-press menu in sync with edits and deletions. */
    fun sync(context: Context, shortcuts: List<Shortcut>) {
        val sm = context.getSystemService(ShortcutManager::class.java)
        val ids = shortcuts.map { it.id }.toSet()
        val pinnedIds = sm.pinnedShortcuts.map { it.id }
        runCatching { sm.updateShortcuts(shortcuts.filter { it.id in pinnedIds }.map { info(context, it) }) }
        val gone = pinnedIds.filter { it !in ids }
        if (gone.isNotEmpty()) sm.disableShortcuts(gone, "This shortcut was deleted")
        val dynamic = shortcuts.take(sm.maxShortcutCountPerActivity.coerceAtMost(4)).map { info(context, it) }
        runCatching { sm.dynamicShortcuts = dynamic }
    }
}

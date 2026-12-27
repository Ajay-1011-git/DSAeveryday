package com.dsaeveryday.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import java.io.File
import kotlin.concurrent.thread

/** Debug builds only: saves every wallpaper style at several stages and screen shapes, so the artwork can be checked. */
class StillsReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        if (i.getBooleanExtra("lockOnly", false)) {
            // Imitates phones that keep a separate lock screen picture beside the live wallpaper.
            val store = Store.get(ctx)
            val (w, h) = Wallpaper.screenSize(ctx)
            val picture = Artwork(w, h, store.rules.available().size).still(Wallpaper.look(store, Store.now()), 0f)
            store.wallpaperId = android.app.WallpaperManager.getInstance(ctx).setBitmap(picture, null, false, android.app.WallpaperManager.FLAG_LOCK)
            store.wallpaperOn = true
            return
        }
        i.getStringExtra("style")?.let { name ->
            // Switches style, list and progress while running, to compare how smoothly each one moves.
            val store = Store.get(ctx)
            store.style = Style.valueOf(name)
            i.getStringExtra("list")?.let { store.list = ProblemList.valueOf(it) }
            val n = i.getIntExtra("solved", -1)
            if (n >= 0) store.update { it.copy(solved = store.rules.available().take(n).associate { p -> p.slug to 1L }) }
            ProgressWidget.refresh(ctx)
            return
        }
        val pieces = i.getIntExtra("pieces", 143)
        val pending = goAsync()
        val dir = ctx.getExternalFilesDir(null)!!
        thread {
            val only = i.getStringExtra("only")?.split(",")
            Style.entries.filter { only == null || it.name in only }.map { style -> thread {
                fun save(name: String, w: Int, h: Int, look: Artwork.Look, t: Float) {
                    val b = Artwork(w, h, pieces).still(look, t)
                    File(dir, "${style.name}_$name.jpg").outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 94, it) }
                }
                val now = Artwork.Look(style, 45, 3, false)
                fun card(name: String, wide: Int, high: Int, look: Artwork.Look, words: WidgetCard.Words) {
                    val d = ctx.resources.displayMetrics.density
                    val b = WidgetCard(ctx, (wide * d).toInt(), (high * d).toInt()).draw(look, 143, words)
                    File(dir, "${style.name}_card_$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
                if (i.getBooleanExtra("cards", false)) {
                    val solved = i.getIntExtra("solved", 6)
                    val size = if (pieces > 200) 250 else 150
                    val at = Artwork.Look(style, solved, 3, false)
                    val say = WidgetCard.Words("3", "to solve today", "Valid Sudoku", "${size - solved} of $size left")
                    fun one(name: String, wide: Int, high: Int, words: WidgetCard.Words = say) {
                        val d = ctx.resources.displayMetrics.density
                        val b = WidgetCard(ctx, (wide * d).toInt(), (high * d).toInt()).draw(at, pieces, words)
                        File(dir, "${style.name}_w_$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    }
                    one("s23", 351, 198)
                    one("low", 351, 92)
                    one("square", 166, 198)
                    one("tall", 351, 400)
                    one("long", 351, 198, say.copy(problem = "Construct Binary Tree From Preorder and Inorder Traversal"))
                    return@thread
                }
                val todo = WidgetCard.Words("3", "to solve today", "Maximum Depth of Binary Tree", "105 of 150 left")
                card("wide", 360, 172, now, todo)
                if (style == Style.TILES) {
                    // The picture shown in the phone's widget picker.
                    val full = WidgetCard(ctx, 1080, 516).draw(now, 143, todo)
                    val small = Bitmap.createScaledBitmap(full, 540, 258, true)
                    @Suppress("DEPRECATION")
                    File(dir, "widget_preview.webp").outputStream().use { small.compress(Bitmap.CompressFormat.WEBP, 88, it) }
                }
                card("done", 360, 172, Artwork.Look(style, 100, 0, true), WidgetCard.Words("Done", "for today", "Next: Find Median from Data Stream", "50 of 150 left"))
                card("small", 172, 172, now, todo)
                val off = WidgetCard.Words("Off", "until Wed 30 Dec", "Next: Maximum Depth of Binary Tree", "105 of 150 left")
                card("off", 360, 172, Artwork.Look(style, 45, 0, false), off)
                card("offsmall", 172, 172, Artwork.Look(style, 45, 0, false), off)
                card("low", 360, 100, now, todo)
                card("big", 360, 360, Artwork.Look(style, 1, 4, false), WidgetCard.Words("4", "to solve today", "Two Sum", "149 of 150 left"))
                save("lock", 1080, 2340, now, 0f)
                save("half", 1080, 2340, now, 0.5f)
                save("home", 1080, 2340, now, 1f)
                save("early", 1080, 2340, Artwork.Look(style, 6, 4, false), 0f)
                save("homefull", 1080, 2340, Artwork.Look(style, pieces, 0, true), 1f)
                for (n in listOf(20, 75, 110, 128, 135, 140)) save("home$n", 1080, 2340, Artwork.Look(style, n * pieces / 143, 3, false), 1f)
                for (n in listOf(20, 75, 110, 128, 135, 140)) save("lock$n", 1080, 2340, Artwork.Look(style, n * pieces / 143, 3, false), 0f)
                save("full", 1080, 2340, Artwork.Look(style, pieces, 0, true), 0f)
                save("short", 720, 1280, Artwork.Look(style, 100, 4, false), 0f)
                save("wide", 1800, 2200, Artwork.Look(style, 0, 4, false), 0f)
            } }.forEach { it.join() }
            android.util.Log.i("Stills", "done")
            pending.finish()
        }
    }
}

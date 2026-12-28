package com.pianoreflex.trainer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.GltfModelEntity
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.Space
import androidx.xr.scenecore.scene
import java.io.File
import java.io.FileOutputStream
import java.util.IdentityHashMap
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.sqrt
import org.robolectric.util.ReflectionHelpers.callInstanceMethod
import org.robolectric.util.ReflectionHelpers.getField

/**
 * Writes down what the app has put in the room, moment by moment: every model and panel that is up, where it
 * is and how large, with the panels drawn to pictures. tools/glasses_view draws it from the player's seat:
 * docs/development.md says how.
 */
internal class RoomFilm(private val activity: MainActivity, private val session: Session, private val out: File) {
  private val ids = IdentityHashMap<Entity, Int>()
  private val since = HashMap<Int, Long>()
  private val pictures = HashMap<Int, Pair<Int, String>>()
  private val frames = StringBuilder()
  private val began = SystemClock.uptimeMillis()
  var count = 0
    private set
  /** Every model file and every panel, by name, that has been up. */
  val seen = sortedSetOf<String>()

  init { out.mkdirs() }

  private fun n(v: Float) = String.format(Locale.US, "%.5f", v)
  private fun placed(e: Entity): String {
    val pose = e.getPose(Space.ACTIVITY)
    val s = e.getNonUniformScale(Space.ACTIVITY)
    val q = pose.rotation
    return "\"p\":[${n(pose.translation.x)},${n(pose.translation.y)},${n(pose.translation.z)}]," +
      "\"q\":[${n(q.x)},${n(q.y)},${n(q.z)},${n(q.w)}],\"s\":[${n(s.x)},${n(s.y)},${n(s.z)}],\"a\":${n(e.getAlpha(Space.ACTIVITY))}"
  }

  // The library's stand-ins for the glasses know what they were made from, but do not offer it.
  private fun asset(e: GltfModelEntity): String {
    val feature = getField<Any>(callInstanceMethod<Any>(e, "getRtGltfEntity\$scenecore"), "feature")
    val loaded = callInstanceMethod<Any>(getField<Any>(feature, "fakeInternal"), "getLoadedGltf\$scenecore_testing")
    return callInstanceMethod<String>(loaded, "getAssetName").replace('\\', '/').removePrefix("studio/")
  }

  /** Panels are drawn as the glasses would draw them, but finer, with [PIXELS] to the metre. Compose needs a window to draw in, so each is lent the activity's. */
  private fun picture(id: Int, e: PanelEntity, view: View): String {
    val size = e.size
    val per = minOf(PIXELS, sqrt(MOST / (size.width * size.height)))
    val w = (size.width * per).roundToInt().coerceIn(8, 4096)
    val h = (size.height * per).roundToInt().coerceIn(8, 4096)
    if (view.parent == null) (activity.window.decorView as ViewGroup).addView(view, FrameLayout.LayoutParams(w, h))
    view.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
    view.layout(0, 0, w, h)
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    view.draw(Canvas(bitmap))
    val pixels = IntArray(w * h)
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
    val hash = pixels.contentHashCode()
    pictures[id]?.let { if (it.first == hash) return it.second }
    val name = "panel-%d-%08x.png".format(id, hash)
    val file = File(out, name)
    if (!file.exists()) FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    bitmap.recycle()
    pictures[id] = hash to name
    return name
  }

  private fun told(e: PanelEntity, view: PaintedView): String {
    val size = e.sizeInPixels
    view.layout(0, 0, size.width, size.height)
    return view.facts().entries.joinToString(",", "{", "}") { (name, values) -> "\"$name\":" + values.joinToString(",", "[", "]") { n(it) } }
  }

  private fun walk(e: Entity, models: MutableList<String>, panels: MutableList<String>, up: MutableSet<Int>) {
    for (child in e.children.toList()) {
      if (!child.isEnabled(false)) continue
      val id = ids.getOrPut(child) { ids.size }
      if (child is GltfModelEntity) {
        up += id
        val from = since.getOrPut(id) { SystemClock.uptimeMillis() - began }
        val file = asset(child)
        seen += file
        models += "{\"id\":$id,\"m\":\"$file\",\"since\":$from,${placed(child)}}"
      } else if (child is PanelEntity && !child.isMainPanelEntity) {
        val name = callInstanceMethod<String>(child.rtEntity, "getName")
        val view = callInstanceMethod<View>(child.rtEntity, "getView")
        // What a shader paints is not drawn here but written down, for the view to paint with the same shader.
        val drawn = if (view is PaintedView) "\"shader\":\"${view.picture}\",\"u\":${told(child, view)}" else "\"i\":\"${picture(id, child, view)}\""
        val size = child.size
        seen += name
        panels += "{\"id\":$id,\"name\":\"$name\",$drawn,\"w\":${n(size.width)},\"h\":${n(size.height)},${placed(child)}}"
      }
      walk(child, models, panels, up)
    }
  }

  fun frame() {
    val models = mutableListOf<String>()
    val panels = mutableListOf<String>()
    val up = mutableSetOf<Int>()
    walk(session.scene.activitySpace, models, panels, up)
    // A model that goes away and comes back plays its animation from the start again.
    since.keys.retainAll(up)
    if (count > 0) frames.append(",\n")
    frames.append("{\"t\":${SystemClock.uptimeMillis() - began},\"models\":[${models.joinToString(",")}],\"panels\":[${panels.joinToString(",")}]}")
    count++
  }

  fun save(eye: Vector3, look: Vector3, keys: String) {
    File(out, "film.json").writeText("{\"eye\":[${n(eye.x)},${n(eye.y)},${n(eye.z)}],\"look\":[${n(look.x)},${n(look.y)},${n(look.z)}],\"keys\":$keys,\"frames\":[\n$frames\n]}")
  }

  private companion object {
    /** Finer than the glasses show, so that a picture taken close to a panel is still sharp. */
    const val PIXELS = 4000f
    /** But a large one is not made of more than this many, which is what the largest gets on the glasses. */
    const val MOST = 2_000_000f
  }
}

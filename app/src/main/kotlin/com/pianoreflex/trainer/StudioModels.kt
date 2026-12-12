package com.pianoreflex.trainer

import android.os.SystemClock
import androidx.xr.runtime.Session
import androidx.xr.scenecore.GltfModel
import java.nio.file.Paths
import kotlinx.coroutines.CancellationException

/**
 * The models the studio is built from, loaded one after another and always in the same order.
 * Loading them side by side has closed the app on the glasses, so nothing here runs in parallel.
 */
internal class StudioModels private constructor(
  val case: GltfModel,
  val ivory: GltfModel,
  val ebony: GltfModel,
  /** The letters on the keys, left out where the device would not load them. */
  val lettering: GltfModel?,
  /** The marker of the guide at a real piano. Without it there is no guide. */
  val marker: GltfModel?,
  val strikes: Map<Strike, GltfModel>,
  val lights: Map<KeyLight, GltfModel>,
  val quick: GltfModel?,
  val reflex: GltfModel?,
  /** The lights of the virtual keys, by asset name. */
  val flash: Map<String, GltfModel>,
  /** The room around the virtual piano, only on an opaque display. */
  val room: GltfModel?,
) {
  companion object {
    /** The key lights of the virtual keyboard, in the order they are loaded. */
    val FLASH_NAMES = listOf("flash_white_ok", "flash_white_bad", "flash_black_ok", "flash_black_bad")

    /**
     * Loads every model. Each one is added to [assets] as soon as it exists, so a load that fails or is
     * cancelled part-way still leaves the caller able to close what was loaded. [onStep] hears what is
     * being loaded, for the message if it fails, and [onEffects] how many of the effects were found.
     */
    suspend fun load(
      session: Session,
      glow: Boolean,
      assets: MutableList<GltfModel>,
      log: (String) -> Unit,
      onStep: (String) -> Unit,
      onEffects: (String) -> Unit,
    ): StudioModels {
      suspend fun load(name: String): GltfModel {
        onStep("loading $name")
        val at = SystemClock.uptimeMillis()
        val model = GltfModel.create(session, Paths.get("studio/$name.glb"))
        assets.add(model)
        log("loaded $name in " + (SystemClock.uptimeMillis() - at) + " ms")
        return model
      }
      suspend fun extra(name: String): GltfModel? = try {
        load(name)
      } catch (e: CancellationException) {
        throw e
      } catch (t: Throwable) {
        log("left out $name: $t")
        null
      }
      val suffix = if (glow) "_glow" else ""
      val case = load("case$suffix")
      val ivory = load("ivory$suffix")
      val ebony = load("ebony$suffix")
      val lettering = (if (glow) extra("letters_glow") else null) ?: extra("letters")
      val marker = extra("guide")
      // A device that refuses an animated effect is offered the symbol standing still, which the app then moves itself.
      val strikes = Strike.values().mapNotNull { kind ->
        (extra(kind.asset) ?: extra(kind.asset + "_still"))?.let { kind to it }
      }.toMap()
      val lights = KeyLight.values().mapNotNull { kind -> extra(kind.asset)?.let { kind to it } }.toMap()
      val quick = extra("key_white_quick")
      val reflex = extra("key_white_reflex")
      onEffects("${strikes.size} of ${Strike.values().size} symbols and ${lights.size} of ${KeyLight.values().size} key lights loaded")
      val flash = FLASH_NAMES.mapNotNull { name -> extra(name)?.let { name to it } }.toMap()
      // The baffles are dark felt and walnut: nothing but a few stray slats on see-through lenses.
      val room = if (glow) null else extra("alcove")
      return StudioModels(case, ivory, ebony, lettering, marker, strikes, lights, quick, reflex, flash, room)
    }
  }
}

package com.pianoreflex.trainer

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The effect models in assets must keep the promises the code that plays them relies on. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StrikeModelsTest {
  private class Model(file: File) {
    val json: JSONObject
    private val bin: ByteBuffer

    init {
      val all = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
      assertEquals("glTF magic", 0x46546C67, all.getInt(0))
      val jsonLength = all.getInt(12)
      json = JSONObject(String(all.array(), 20, jsonLength))
      bin = ByteBuffer.wrap(all.array(), 20 + jsonLength + 8, all.getInt(20 + jsonLength)).slice().order(ByteOrder.LITTLE_ENDIAN)
    }

    fun floats(accessor: Int): FloatArray {
      val a = json.getJSONArray("accessors").getJSONObject(accessor)
      val view = json.getJSONArray("bufferViews").getJSONObject(a.getInt("bufferView"))
      val width = mapOf("SCALAR" to 1, "VEC3" to 3, "VEC4" to 4).getValue(a.getString("type"))
      return FloatArray(a.getInt("count") * width) { bin.getFloat(view.getInt("byteOffset") + it * 4) }
    }
  }

  @Test fun everyEffectHasOneAnimationOfTheLengthTheAppExpects() {
    for (kind in Strike.values()) {
      val model = Model(File("src/main/assets/studio/${kind.asset}.glb"))
      val animations = model.json.getJSONArray("animations")
      assertEquals(kind.asset, 1, animations.length())
      val samplers = animations.getJSONObject(0).getJSONArray("samplers")
      val times = model.floats(samplers.getJSONObject(0).getInt("input"))
      assertEquals(kind.asset, kind.millis / 1000f, times.last(), .001f)
      assertEquals(kind.asset, 0f, times.first(), 0f)
    }
  }

  @Test fun everyPartHasShrunkAwayBeforeTheAppHidesTheEffect() {
    for (kind in Strike.values()) {
      val model = Model(File("src/main/assets/studio/${kind.asset}.glb"))
      val animation = model.json.getJSONArray("animations").getJSONObject(0)
      val samplers = animation.getJSONArray("samplers")
      val channels = animation.getJSONArray("channels")
      val nodes = model.json.getJSONArray("nodes")
      val sized = mutableSetOf<Int>()
      for (c in 0 until channels.length()) {
        val channel = channels.getJSONObject(c)
        val target = channel.getJSONObject("target")
        if (target.getString("path") != "scale") continue
        sized.add(target.getInt("node"))
        val sampler = samplers.getJSONObject(channel.getInt("sampler"))
        val times = model.floats(sampler.getInt("input"))
        val sizes = model.floats(sampler.getInt("output"))
        val hiddenFrom = (kind.millis - PianoStrikeEffects.TAIL_MS) / 1000f
        for (i in times.indices) {
          // A full frame of margin before the moment of hiding, for a device that is a little late.
          if (times[i] >= hiddenFrom - .034f) assertTrue("${kind.asset} node ${target.getInt("node")} at ${times[i]} s", sizes[i * 3] <= .0011f)
        }
        // And nothing shows on the very first frame except what is meant to burst out of nothing.
        assertTrue(sizes.all { it >= .0009f })
      }
      // Every drawn part is animated, so none is left hanging in the air at the end.
      for (n in 0 until nodes.length()) if (nodes.getJSONObject(n).has("mesh")) assertTrue("${kind.asset} node $n", n in sized)
    }
  }

  @Test fun theRestingPoseIsACompleteSymbolForDevicesThatDoNotAnimate() {
    for (kind in Strike.values()) {
      val nodes = Model(File("src/main/assets/studio/${kind.asset}.glb")).json.getJSONArray("nodes")
      // The first part is the symbol itself: the check, the cross, the glint or the crown.
      val symbol = nodes.getJSONObject(0)
      assertTrue(kind.asset, symbol.getJSONArray("scale").getDouble(0) > .9)
      val visible = (0 until nodes.length()).count { nodes.getJSONObject(it).optJSONArray("scale")?.getDouble(0)?.let { size -> size > .3 } == true }
      assertTrue(kind.asset, visible >= 4)
    }
  }
}

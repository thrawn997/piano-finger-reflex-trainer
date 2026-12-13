package com.pianoreflex.trainer

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    fun shorts(accessor: Int): IntArray {
      val a = json.getJSONArray("accessors").getJSONObject(accessor)
      val view = json.getJSONArray("bufferViews").getJSONObject(a.getInt("bufferView"))
      return IntArray(a.getInt("count")) { bin.getShort(view.getInt("byteOffset") + it * 2).toInt() and 0xFFFF }
    }

    val binLength get() = bin.limit()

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
        assertTrue(sizes.all { it >= .0009f })
      }
      // Every drawn part is animated, so none is left hanging in the air at the end.
      for (n in 0 until nodes.length()) if (nodes.getJSONObject(n).has("mesh")) assertTrue("${kind.asset} node $n", n in sized)
    }
  }

  @Test fun theRestingPoseIsACompleteSymbolForDevicesThatDoNotAnimate() {
    for (kind in Strike.values()) {
      val model = Model(File("src/main/assets/studio/${kind.asset}.glb"))
      val nodes = model.json.getJSONArray("nodes")
      assertTrue(kind.asset, nodes.getJSONObject(0).getJSONArray("scale").getDouble(0) > .9)
      val animation = model.json.getJSONArray("animations").getJSONObject(0)
      val channels = animation.getJSONArray("channels")
      for (i in 0 until channels.length()) {
        val channel = channels.getJSONObject(i)
        val target = channel.getJSONObject("target")
        val node = nodes.getJSONObject(target.getInt("node"))
        val path = target.getString("path")
        val bind = node.getJSONArray(path)
        val sampler = animation.getJSONArray("samplers").getJSONObject(channel.getInt("sampler"))
        val first = model.floats(sampler.getInt("output"))
        for (component in 0 until bind.length()) {
          assertEquals("${kind.asset} ${node.getString("name")} $path", bind.getDouble(component).toFloat(), first[component], .00001f)
        }
      }
    }
  }

  private val studio = File("src/main/assets/studio")
  private val stills = Strike.values().map { it.asset + "_still" }
  private val masteryModels = listOf("key_white_quick", "key_white_reflex")
  private val everyModel = Strike.values().map { it.asset } + stills + KeyLight.values().map { it.asset } + masteryModels + "key_line" + SpatialSongs.ASSETS

  /**
   * The glasses' renderer refuses a model whose shapes come without a list of the order to join
   * their corners in. It reports "Invalid index range", the model is left out, and the player sees
   * nothing at the key. That is how the first effects, written as bare triangles, went missing.
   */
  @Test fun everyShapeCarriesItsOwnIndexListBecauseTheGlassesRefuseAModelWithoutOne() {
    for (name in everyModel) {
      val model = Model(File(studio, "$name.glb"))
      val accessors = model.json.getJSONArray("accessors")
      val views = model.json.getJSONArray("bufferViews")
      val meshes = model.json.getJSONArray("meshes")
      val used = mutableSetOf<Int>()
      for (m in 0 until meshes.length()) {
        val primitives = meshes.getJSONObject(m).getJSONArray("primitives")
        for (p in 0 until primitives.length()) {
          val primitive = primitives.getJSONObject(p)
          assertTrue("$name mesh $m has no index list", primitive.has("indices"))
          val indices = accessors.getJSONObject(primitive.getInt("indices"))
          // The same form as every model the glasses are known to take: 16-bit, in a view of its own marked as an index list.
          assertEquals(name, 5123, indices.getInt("componentType"))
          assertEquals(name, "SCALAR", indices.getString("type"))
          assertEquals(name, 34963, views.getJSONObject(indices.getInt("bufferView")).getInt("target"))
          assertTrue("$name shares an index list between shapes", used.add(primitive.getInt("indices")))
          val order = model.shorts(primitive.getInt("indices"))
          assertTrue(name, order.isNotEmpty() && order.size % 3 == 0)
          val corners = accessors.getJSONObject(primitive.getJSONObject("attributes").getInt("POSITION")).getInt("count")
          assertEquals(name, corners, accessors.getJSONObject(primitive.getJSONObject("attributes").getInt("NORMAL")).getInt("count"))
          assertTrue("$name joins a corner it does not have", order.all { it < corners })
          // And every corner is used, so nothing in the file is dead weight.
          assertEquals(name, corners, order.toSet().size)
        }
      }
      for (v in 0 until views.length()) {
        val view = views.getJSONObject(v)
        assertEquals(name, 0, view.getInt("byteOffset") % 4)
        assertTrue(name, view.getInt("byteOffset") + view.getInt("byteLength") <= model.binLength)
      }
    }
  }

  /**
   * The song runway is drawn the way the strike symbols and key lights are: each shape glowing in a
   * colour of its own. Those are known to show on see-through glasses, where a shape left dark is
   * simply not there. Colours painted on the corners of an unlit shape are not known to show, and
   * nothing else in the studio depends on them.
   */
  @Test fun theSongRunwayGlowsTheWayTheSymbolsKnownToShowOnTheGlassesDo() {
    assertEquals(52, SpatialSongs.ASSETS.size)
    assertTrue(SpatialSongs.ASSETS.containsAll(SpatialSongs.ACCENTS))
    assertTrue("strike_star_still" in SpatialSongs.ASSETS)
    for (name in SpatialSongs.ASSETS) {
      val model = Model(File(studio, "$name.glb"))
      val used = model.json.getJSONArray("extensionsUsed")
      assertEquals(name, listOf("KHR_materials_emissive_strength"), (0 until used.length()).map { used.getString(it) })
      val materials = model.json.getJSONArray("materials")
      val primitives = model.json.getJSONArray("meshes").getJSONObject(0).getJSONArray("primitives")
      var brightest = 0.0
      for (p in 0 until primitives.length()) {
        val primitive = primitives.getJSONObject(p)
        val attributes = primitive.getJSONObject("attributes")
        assertEquals(name, setOf("POSITION", "NORMAL"), attributes.keys().asSequence().toSet())
        val material = materials.getJSONObject(primitive.getInt("material"))
        assertFalse(name, material.getJSONObject("extensions").has("KHR_materials_unlit"))
        val glow = material.getJSONArray("emissiveFactor")
        val base = material.getJSONObject("pbrMetallicRoughness").getJSONArray("baseColorFactor")
        for (c in 0..2) assertEquals(name, glow.getDouble(c), base.getDouble(c), 0.0)
        brightest = maxOf(brightest, (0..2).maxOf { glow.getDouble(it) })
      }
      assertTrue("$name has nothing bright enough to see", brightest >= .85)
    }
  }

  @Test fun eachEffectHasAStillSymbolInThePlainestFormForADeviceThatRefusesTheAnimatedOne() {
    for (kind in Strike.values()) {
      val model = Model(File(studio, "${kind.asset}_still.glb"))
      assertFalse(kind.asset, model.json.has("animations"))
      val nodes = model.json.getJSONArray("nodes")
      assertEquals(kind.asset, 1, nodes.length())
      val node = nodes.getJSONObject(0)
      // Nothing for the app to undo: the symbol is already where and as big as it rests in the animated effect.
      assertFalse(kind.asset, node.has("scale") || node.has("rotation") || node.has("translation") || node.has("children"))
      assertEquals(kind.asset, 1, model.json.getJSONArray("meshes").length())
      val primitive = model.json.getJSONArray("meshes").getJSONObject(0).getJSONArray("primitives")
      val sculpted = kind == Strike.RIGHT || kind == Strike.WRONG || kind.asset.startsWith("strike_finger_")
      assertEquals(kind.asset, if (sculpted) 2 else 1, primitive.length())
      if (kind.asset.startsWith("strike_finger_")) {
        val lit = model.json.getJSONArray("materials").getJSONObject(primitive.getJSONObject(1).getInt("material"))
        assertEquals("Cream finger", lit.getString("name"))
      }
      val bounds = model.json.getJSONArray("accessors").getJSONObject(primitive.getJSONObject(0).getJSONObject("attributes").getInt("POSITION"))
      val wide = bounds.getJSONArray("max").getDouble(0) - bounds.getJSONArray("min").getDouble(0)
      val tall = bounds.getJSONArray("max").getDouble(1) - bounds.getJSONArray("min").getDouble(1)
      assertTrue("${kind.asset} $wide by $tall", wide in .008..0.026 && tall in .008..0.026)
      // The same colour as the animated symbol.
      val animated = Model(File(studio, "${kind.asset}.glb")).json
      val symbolMesh = animated.getJSONArray("meshes").getJSONObject(animated.getJSONArray("nodes").getJSONObject(0).getInt("mesh"))
      val colour = animated.getJSONArray("materials").getJSONObject(symbolMesh.getJSONArray("primitives").getJSONObject(0).getInt("material"))
      assertEquals(colour.getString("name"), model.json.getJSONArray("materials").getJSONObject(0).getString("name"))
    }
  }

  @Test fun theKeyLightsAreTheShapeOfAKeyTopAndLieWhereTheAppExpectsThem() {
    for (light in KeyLight.values()) {
      val model = Model(File(studio, "${light.asset}.glb")).json
      assertFalse(light.asset, model.has("animations"))
      assertEquals(light.asset, 1, model.getJSONArray("nodes").length())
      val primitives = model.getJSONArray("meshes").getJSONObject(0).getJSONArray("primitives")
      // A bright rim and a dimmer middle, so the key shows through.
      assertEquals(light.asset, 2, primitives.length())
      val materials = model.getJSONArray("materials")
      val rim = materials.getJSONObject(primitives.getJSONObject(0).getInt("material")).getJSONArray("emissiveFactor")
      val middle = materials.getJSONObject(primitives.getJSONObject(1).getInt("material")).getJSONArray("emissiveFactor")
      for (c in 0..2) assertTrue(light.asset, middle.getDouble(c) <= rim.getDouble(c) * .7)
      // Red for a wrong note, green for a right one, and amber between the two for the right note with the wrong hand.
      val red = rim.getDouble(0)
      val green = rim.getDouble(1)
      if (light == KeyLight.WHITE_HAND) {
        assertTrue(light.asset, green in red * .5..red * .75 && rim.getDouble(2) < red * .2)
      } else {
        assertEquals(light.asset, light.wrong, red > green)
        if (light.wrong) assertTrue(light.asset, green < red * .4)
      }
      assertKeyLightBounds(light.asset, model, light == KeyLight.BLACK_OK || light == KeyLight.BLACK_BAD)
    }
    for (name in masteryModels) {
      val model = Model(File(studio, "$name.glb")).json
      assertFalse(name, model.has("animations"))
      assertEquals(name, 2, model.getJSONArray("meshes").getJSONObject(0).getJSONArray("primitives").length())
      assertKeyLightBounds(name, model, false)
    }
  }

  private fun assertKeyLightBounds(name: String, model: org.json.JSONObject, black: Boolean) {
    val primitives = model.getJSONArray("meshes").getJSONObject(0).getJSONArray("primitives")
    val low = DoubleArray(3) { Double.MAX_VALUE }
    val high = DoubleArray(3) { -Double.MAX_VALUE }
    for (p in 0 until primitives.length()) {
      val bounds = model.getJSONArray("accessors").getJSONObject(primitives.getJSONObject(p).getJSONObject("attributes").getInt("POSITION"))
      for (c in 0..2) {
        low[c] = minOf(low[c], bounds.getJSONArray("min").getDouble(c))
        high[c] = maxOf(high[c], bounds.getJSONArray("max").getDouble(c))
      }
    }
    assertEquals(name, 0.0, low[0] + high[0], .00001)
    assertTrue(name, high[0] - low[0] < (if (black) .6 else .9) * KeyboardSpan.FULL_SIZE_PITCH)
    assertTrue(name, high[0] - low[0] > (if (black) .35 else .75) * KeyboardSpan.FULL_SIZE_PITCH)
    assertTrue(name, high[1] - low[1] in .0003..0.002)
    if (black) {
      assertTrue(name, high[2] - low[2] > .06)
      assertTrue(name, high[2] < -.035 && low[2] < -.10 && low[1] > .008)
    } else {
      // White key lights stay on the wide front apron (+8 mm to -36 mm) so they never overhang black keys (-40 mm).
      assertTrue(name, high[2] - low[2] in .038..0.048)
      assertTrue(name, high[2] in .002..0.012 && low[2] in -.040..-.030 && low[1] == 0.0)
    }
  }
}

package com.pianoreflex.trainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the virtual keyboard's parts go, worked out without a device. */
class StudioPlacementTest {
  @Test fun keysAreBuiltLowToHighWithEachBlackKeyRightAfterItsWhiteNeighbour() {
    val slots = StudioPlacement.keySlots()
    assertEquals(StudioKeys.KEY_COUNT, slots.size)
    assertEquals((0 until StudioKeys.KEY_COUNT).toList(), slots.map { it.semitone })
    assertEquals(StudioKeys.WHITE_COUNT, slots.count { it.white })
    for (slot in slots) assertEquals(StudioKeys.isWhite(slot.semitone), slot.white)
    val whites = slots.filter { it.white }
    for ((index, slot) in whites.withIndex()) {
      assertEquals(StudioKeys.whiteX(index), slot.at.x, 0f)
      assertEquals(0f, slot.at.y, 0f)
      assertEquals(0f, slot.at.z, 0f)
    }
    // C sharp sits to the right of C, raised and set back.
    val cSharp = slots[1]
    assertFalse(cSharp.white)
    assertEquals(StudioKeys.whiteX(0) + StudioKeys.BLACK_DX, cSharp.at.x, 0f)
    assertEquals(StudioKeys.BLACK_DY, cSharp.at.y, 0f)
    assertEquals(StudioKeys.BLACK_DZ, cSharp.at.z, 0f)
  }

  @Test fun theKeyboardStandsJustBelowThePromptPanelTiltedToThePlayer() {
    val pose = StudioPlacement.standPose(.5f)
    assertEquals(0f, pose.translation.x, 0f)
    assertEquals(-.29f, pose.translation.y, 1e-6f)
    assertEquals(.48f, pose.translation.z, 0f)
    assertEquals(14f, pose.rotation.eulerAngles.x, .01f)
  }

  @Test fun theNumbersPanelStandsToTheRightOfThePromptPanelTurnedIn() {
    val pose = StudioPlacement.statsPose(.6f)
    assertEquals(.46f, pose.translation.x, 1e-6f)
    assertEquals(0f, pose.translation.y, 0f)
    assertEquals(.08f, pose.translation.z, 0f)
    assertEquals(-18f, pose.rotation.eulerAngles.y, .01f)
  }

  @Test fun underTheHandsTheKeyboardOnlyTurnsAboutTheUprightAxis() {
    val quarter = (Math.PI / 2).toFloat()
    val pose = StudioPlacement.handsPose(floatArrayOf(.1f, -.2f, -.4f, quarter))
    assertEquals(.1f, pose.translation.x, 0f)
    assertEquals(-.2f, pose.translation.y, 0f)
    assertEquals(-.4f, pose.translation.z, 0f)
    assertEquals(0f, pose.rotation.x, 0f)
    assertEquals(0f, pose.rotation.z, 0f)
    assertEquals(90f, pose.rotation.eulerAngles.y, .01f)
    assertTrue(StudioPlacement.describe(pose).startsWith("at 0.10 -0.20 -0.40 m"))
  }
}

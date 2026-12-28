package com.pianoreflex.trainer

import android.os.Looper
import android.view.View
import java.time.Duration
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers.callInstanceMethod
import org.robolectric.util.ReflectionHelpers.getField

/** Verifies the interactive multi-slide Lesson Guide across all 10 steps, including live piano mirroring. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LessonGuideTest {
  @Before fun setUp() {
    roomQuestionAnswered()
    ShadowChoreographer.setPaused(true)
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
  }

  @Test fun everyStepHasStructuredSlidesWithInteractiveStaffForReadingLessons() {
    val res = RuntimeEnvironment.getApplication().resources
    for (step in 1..LessonPath.STEPS) {
      val slides = LessonGuide.slidesFor(res, step)
      assertTrue("step $step has at least 2 guide slides", slides.size >= 2)
      for (slide in slides) {
        assertTrue(slide.title.isNotEmpty())
        assertTrue(slide.body.isNotEmpty())
      }
    }
    val treble = LessonGuide.slidesFor(res, 5)
    assertEquals(4, treble.size)
    assertTrue(treble[0].interactiveStaff && !treble[0].bass)
    assertEquals(listOf(60, 64, 67), treble[2].anchors.map { it.midi })

    val bass = LessonGuide.slidesFor(res, 8)
    assertEquals(4, bass.size)
    assertTrue(bass[0].interactiveStaff && bass[0].bass)
    assertEquals(listOf(60, 53, 48), bass[2].anchors.map { it.midi })
  }

  @Test fun guideStepsForwardBackwardReplaysMirrorsPianoAndPersistsSeenState() {
    shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature("android.software.xr.api.spatial", true)
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    // Simulate player who has just passed Lesson 1 (steps 1..4) and arrived at Step 5 (Staff notes).
    val prefs = getField<android.content.SharedPreferences>(activity, "prefs")
    prefs.edit().putInt("pathReached", 0b1111).commit()
    callInstanceMethod<Unit>(activity, "refreshPath", org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false))
    activity.findViewById<View>(R.id.studioSpace).performClick()
    clock.idle()
    activity.findViewById<View>(R.id.studioInstrument).performClick()
    clock.idle()

    val studio = getField<SpatialStudio>(activity, "studio")
    val dock = getField<SpatialDock>(studio, "dock")
    fun waitTap() {
      ShadowSystemClock.advanceBy(Duration.ofMillis(SpatialDock.TAP_GAP_MS))
      clock.idle()
    }

    assertEquals("Staff notes", dock.face.title)
    assertTrue("Step 5 guide starts unseen and highlights Guide", dock.face.guideUnseen)
    assertEquals("Stage 1/3 · C4–G4", dock.face.stageLabel)
    assertTrue(2 in dock.face.unseenLessons)

    // Open Lesson 2 Guide from Home.
    waitTap()
    dock.openGuide(5, fromLessons = false)
    clock.idle()
    assertEquals(Page.GUIDE, dock.face.page)
    assertEquals(5, dock.face.guideState.step)
    assertEquals(0, dock.face.guideState.slide)
    assertEquals(GuideCue.Anchors(listOf(Staff.MIDDLE_C, Staff.TREBLE_LANDMARK_MIDI)), dock.guideAnchorCue())

    // Playing keys on the piano live-mirrors onto the interactive staff guide!
    assertTrue(dock.guideNotePlayed(64)) // E4
    assertEquals(64, dock.face.guideState.liveMidi)

    // Step forward to Slide 2 -> Slide 3 (3 anchors) -> press all 3 anchors!
    waitTap(); dock.guideNext(); clock.idle()
    assertEquals(1, dock.face.guideState.slide)
    waitTap(); dock.guideNext(); clock.idle()
    assertEquals(2, dock.face.guideState.slide)
    assertEquals(GuideCue.Anchors(listOf(60, 64, 67)), dock.guideAnchorCue())
    dock.guideNotePlayed(60)
    dock.guideNotePlayed(64)
    dock.guideNotePlayed(67)
    assertEquals(setOf(60, 64, 67), dock.face.guideState.hitAnchors)

    // Step to Slide 4 (last slide): marks Step 5 guide seen!
    waitTap(); dock.guideNext(); clock.idle()
    assertEquals(3, dock.face.guideState.slide)
    assertFalse("reaching the final slide marks the guide seen", dock.face.guideUnseen)
    assertTrue(activity.guideSeen(5))

    // Replay returns cleanly to Slide 1; Back from Slide 1 returns to Home.
    waitTap(); dock.guideReplay(); clock.idle()
    assertEquals(0, dock.face.guideState.slide)
    assertTrue(dock.face.guideState.hitAnchors.isEmpty())
    waitTap(); dock.guidePrev(); clock.idle()
    assertEquals(Page.HOME, dock.face.page)

    // Open Lesson 4 Guide straight from the Lessons page, then Back returns to Lessons.
    waitTap(); dock.open(Page.LESSONS); clock.idle()
    waitTap(); dock.openLesson(4); clock.idle()
    waitTap(); dock.openLessonGuide(4); clock.idle()
    assertEquals(Page.GUIDE, dock.face.page)
    assertEquals(8, dock.face.guideState.step) // Bass staff notes is first step of Lesson 4
    assertEquals(GuideCue.Anchors(listOf(Staff.BASS_LANDMARK_MIDI, Staff.MIDDLE_C)), dock.guideAnchorCue())
    waitTap(); dock.guidePrev(); clock.idle()
    assertEquals(Page.LESSONS, dock.face.page)

    // Start practice directly from the Guide!
    waitTap(); dock.openLessonGuide(2); clock.idle()
    waitTap(); dock.guideStart(); clock.idle()
    assertTrue(activity.studioHost().roundRunning())
    assertEquals(StatsStore.STAFF, activity.activeHistoryMode())

    controller.pause().stop().destroy()
  }
}

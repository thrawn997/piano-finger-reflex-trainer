package com.pianoreflex.trainer

import android.content.Context
import android.content.SharedPreferences
import android.os.Looper
import android.view.View
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.scene
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.navigation.NavigationBarView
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
import org.robolectric.util.ReflectionHelpers.setField

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DeviceQuestionsTest {
  @Before fun theRoomQuestionWasAnsweredBefore() = roomQuestionAnswered()

  private fun freshPrefs(name: String): SharedPreferences =
    RuntimeEnvironment.getApplication().getSharedPreferences(name, Context.MODE_PRIVATE).also { it.edit().clear().commit() }

  @Test fun storeOrdersImportantFirstCapsAtFiveAndDeduplicates() {
    val json = """
      {
        "release": "2.31.0",
        "questions": [
          {"pr": 10, "important": false, "question": "Q10 ordinary?"},
          {"pr": 11, "important": true, "question": "Q11 important?"},
          {"pr": 12, "important": false, "question": "Q12 ordinary?"},
          {"pr": 11, "important": false, "question": "Q11 duplicate ignored"},
          {"pr": 13, "important": true, "question": "Q13 second important?"},
          {"pr": 0, "important": true, "question": "Invalid PR ignored"},
          {"pr": 14, "important": false, "question": "   "},
          {"pr": 15, "important": false, "question": "Q15 third ordinary?"},
          {"pr": 16, "important": false, "question": "Q16 fourth ordinary?"},
          {"pr": 17, "important": false, "question": "Q17 overflow beyond cap?"}
        ]
      }
    """.trimIndent()
    val bundle = DeviceQuestions.parse(json)
    assertEquals("2.31.0", bundle.release)
    assertEquals(DeviceQuestions.MAX_QUESTIONS, bundle.questions.size)
    assertEquals(listOf(11, 13, 10, 12, 15), bundle.questions.map { it.pr })
    assertEquals(listOf(true, true, false, false, false), bundle.questions.map { it.important })

    val store = DeviceQuestions(freshPrefs("q_order"), bundle)
    assertEquals(5, store.remainingCount)
    assertEquals(11, store.next()!!.pr)
  }

  @Test fun fineAndNotRightPersistAcrossRestartsWhileLaterReturnsOnNextRound() {
    val prefs = freshPrefs("q_persist")
    val bundle = DeviceQuestionBundle(
      "2.31.0",
      listOf(
        DeviceQuestion(86, "Does the panel sit to the right without covering the keys?", important = true),
        DeviceQuestion(42, "Do the gold stars appear at ten in a row?", important = false),
      ),
    )
    val store = DeviceQuestions(prefs, bundle)
    assertEquals(86, store.next()!!.pr)

    // Answering Later rotates PR #86 to the back and does not permanently dismiss it.
    val laterLine = store.record(store.next()!!, QuestionAnswer.LATER)
    assertEquals("device question PR #86 (Later): Does the panel sit to the right without covering the keys?", laterLine)
    assertEquals(2, store.remainingCount)
    assertEquals(42, store.next()!!.pr)

    // Answering Fine permanently dismisses PR #42.
    val fineLine = store.record(store.next()!!, QuestionAnswer.FINE)
    assertEquals("device question PR #42 (Fine): Do the gold stars appear at ten in a row?", fineLine)
    assertEquals(1, store.remainingCount)
    assertEquals(86, store.next()!!.pr)

    // With only PR #86 left, Later still brings it back on the next round.
    store.record(store.next()!!, QuestionAnswer.LATER)
    assertEquals(1, store.remainingCount)
    assertEquals(86, store.next()!!.pr)

    // Across an app restart, PR #42 stays answered while PR #86 is still waiting.
    val reopened = DeviceQuestions(prefs, bundle)
    assertEquals(1, reopened.remainingCount)
    assertEquals(86, reopened.next()!!.pr)

    // Answering Not right permanently dismisses PR #86 too.
    val notRightLine = reopened.record(reopened.next()!!, QuestionAnswer.NOT_RIGHT)
    assertEquals("device question PR #86 (Not right): Does the panel sit to the right without covering the keys?", notRightLine)
    assertEquals(0, reopened.remainingCount)
    assertNull(reopened.next())

    val afterAll = DeviceQuestions(prefs, bundle)
    assertNull(afterAll.next())

    // A later release with its own bundled questions starts fresh.
    val nextRelease = DeviceQuestions(prefs, bundle.copy(release = "2.32.0"))
    assertEquals(2, nextRelease.remainingCount)
  }

  @Test fun missingOrMalformedAssetReturnsEmptySafely() {
    assertTrue(DeviceQuestions.parse("").questions.isEmpty())
    assertTrue(DeviceQuestions.parse("not json").questions.isEmpty())
    assertTrue(DeviceQuestions.parse("""{"release":"2.31.0"}""").questions.isEmpty())
    val app = RuntimeEnvironment.getApplication()
    assertTrue(DeviceQuestions.fromAssets(app, "no-such-device-questions.json").questions.isEmpty())
    val bundled = DeviceQuestions.fromAssets(app)
    assertTrue(bundled.questions.size <= DeviceQuestions.MAX_QUESTIONS)
  }

  private class StudioFixture {
    val controller = kotlin.run {
      ShadowChoreographer.setPaused(true)
      ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
      shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature("android.software.xr.api.spatial", true)
      Robolectric.buildActivity(MainActivity::class.java).setup()
    }
    val activity: MainActivity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    val studio = getField<SpatialStudio>(activity, "studio")
    val prefs = getField<SharedPreferences>(activity, "prefs")
    val session get() = getField<Session?>(studio, "session")
    val window get() = session!!.scene.mainPanelEntity
    val statsPanel get() = getField<PanelEntity?>(studio, "statsPanel")
    val dock get() = getField<StudioConsole?>(studio, "dock") as? SpatialDock
    val guide get() = getField<RealPianoGuide?>(studio, "guide")
    val questionPanel get() = getField<DeviceQuestionPanel?>(studio, "questionPanel")
    val questionEntity get() = questionPanel?.let { getField<PanelEntity?>(it, "panel") }

    init {
      click(R.id.studioSpace)
    }

    fun click(id: Int) {
      activity.findViewById<View>(id).performClick()
      clock.idle()
    }

    fun pass(ms: Long) {
      ShadowSystemClock.advanceBy(Duration.ofMillis(ms))
      clock.idle()
    }

    fun playOneKeyRound() {
      setField(activity, "roundLength", 1)
      click(R.id.btnStart)
      assertTrue(activity.studioHost().roundRunning())
      click(R.id.btnPlayed)
      clock.idleFor(Duration.ofSeconds(1))
      assertFalse(activity.studioHost().roundRunning())
    }
  }

  @Test fun panelAppearsToTheRightAfterRoundEndsLogsAnswerAndNeverAppearsDuringRound() {
    val s = StudioFixture()
    val bundle = DeviceQuestionBundle(
      "2.31.0",
      listOf(
        DeviceQuestion(86, "Does the question panel sit to the right without covering the keys?", important = true),
        DeviceQuestion(42, "Do the gold stars appear beside the check?", important = false),
      ),
    )
    s.studio.questions = DeviceQuestions(s.prefs, bundle)

    // Switch to real piano with aligned keys so the mini dock is active.
    s.click(R.id.studioInstrument)
    val span = KeyboardSpan.measure(GuidePoint(48, Vector3(-.20f, .82f, -.52f)), GuidePoint(60, Vector3(-.0355f, .82f, -.52f)))!!
    setField(s.guide!!, "span", span)
    callInstanceMethod<Unit>(s.guide!!, "cardView")
    callInstanceMethod<Unit>(s.guide!!, "updateButton")
    s.guide!!.show(true)
    callInstanceMethod<Unit>(s.studio, "refresh")
    s.pass(300)

    // No panel before a round or during a round.
    assertNull(s.questionPanel)
    setField(s.activity, "roundLength", 1)
    s.click(R.id.btnStart)
    assertTrue(s.activity.studioHost().roundRunning())
    assertFalse(s.questionPanel?.shown == true)

    // Finishing the round offers the important question first, placed cleanly to the right of the mini dock.
    s.click(R.id.btnPlayed)
    s.clock.idleFor(Duration.ofSeconds(1))
    assertFalse(s.activity.studioHost().roundRunning())
    assertNotNull(s.questionPanel)
    assertTrue(s.questionPanel!!.shown)
    assertTrue(s.questionEntity!!.isEnabled())
    assertEquals(86, s.questionPanel!!.current!!.pr)

    val dockPose = s.dock!!.anchorPose()!!.first
    val qPose = s.questionEntity!!.getPose()
    val localOffset = dockPose.rotation.inverse * (qPose.translation - dockPose.translation)
    val minRightX = SpatialDock.WIDTH / 2f + DeviceQuestionPanel.SIDE_GAP + DeviceQuestionPanel.WIDTH / 2f
    assertEquals("question panel sits strictly to the right of the mini dock", minRightX, localOffset.x, .002f)
    assertTrue("question panel sits well above the keys and prompt card", qPose.translation.y > span.promptPose.translation.y + .05f)

    // Answering Fine logs one line naming the PR and answer, hides the panel, and ignores a duplicate bounce tap.
    s.pass(DeviceQuestionPanel.TAP_GAP_MS)
    val logAfterFine = captureLog {
      assertTrue(s.questionPanel!!.choose(QuestionAnswer.FINE))
      assertFalse("duplicate tap ignored", s.questionPanel!!.choose(QuestionAnswer.NOT_RIGHT))
    }
    assertFalse(s.questionPanel!!.shown)
    assertFalse(s.questionEntity!!.isEnabled())
    assertTrue(logAfterFine.contains("device question PR #86 (Fine): Does the question panel sit to the right without covering the keys?"))
    assertFalse(logAfterFine.contains("device question PR #86 (Not right)"))

    // Round 2 offers PR #42; answering Later hides it and brings it back after Round 3.
    s.playOneKeyRound()
    assertTrue(s.questionPanel!!.shown)
    assertEquals(42, s.questionPanel!!.current!!.pr)
    s.pass(DeviceQuestionPanel.TAP_GAP_MS)
    val logAfterLater = captureLog {
      assertTrue(s.questionPanel!!.choose(QuestionAnswer.LATER))
    }
    assertFalse(s.questionPanel!!.shown)
    assertTrue(logAfterLater.contains("device question PR #42 (Later): Do the gold stars appear beside the check?"))

    // Starting a round while a question is up hides it immediately.
    s.playOneKeyRound()
    assertTrue(s.questionPanel!!.shown)
    assertEquals(42, s.questionPanel!!.current!!.pr)
    setField(s.activity, "roundLength", 2)
    s.click(R.id.btnStart)
    assertFalse("question panel hides as soon as a new round begins", s.questionPanel!!.shown)
    assertFalse(s.questionEntity!!.isEnabled())

    // Stopping the round brings PR #42 back; answering Not right finishes the queue.
    s.click(R.id.btnStart)
    assertTrue(s.questionPanel!!.shown)
    assertEquals(42, s.questionPanel!!.current!!.pr)
    s.pass(DeviceQuestionPanel.TAP_GAP_MS)
    val logAfterNotRight = captureLog {
      assertTrue(s.questionPanel!!.choose(QuestionAnswer.NOT_RIGHT))
    }
    assertTrue(logAfterNotRight.contains("device question PR #42 (Not right): Do the gold stars appear beside the check?"))

    // No more questions remain on the next round.
    s.playOneKeyRound()
    assertFalse(s.questionPanel!!.shown)

    s.controller.pause().stop().destroy()
  }

  @Test fun virtualPianoPlacementClearsWindowStatsPanelAndKeys() {
    val s = StudioFixture()
    s.studio.questions = DeviceQuestions(
      s.prefs,
      DeviceQuestionBundle("2.31.0", listOf(DeviceQuestion(86, "Readable to the right?", important = true))),
    )
    // Stay in virtual piano mode (full window + statsPanel visible).
    assertTrue(s.window.isEnabled())
    assertTrue(s.statsPanel!!.isEnabled())
    s.playOneKeyRound()
    assertTrue(s.questionPanel!!.shown)

    val standPose = s.window.getPose()
    val qPose = s.questionEntity!!.getPose()
    val localOffset = standPose.rotation.inverse * (qPose.translation - standPose.translation)
    assertTrue("to the right of the prompt window", localOffset.x > s.window.size.width / 2f)
    assertTrue("above the numbers panel without overlapping it",
      localOffset.y >= DeviceQuestionPanel.STATS_HEIGHT / 2f + DeviceQuestionPanel.HEIGHT / 2f + .02f)

    s.controller.pause().stop().destroy()
  }

  @Test fun noPanelWhenNoQuestionsOrSettingsSwitchIsOffOrStoppingApp() {
    val s = StudioFixture()
    // 1. No bundled questions: finishing a round never allocates or shows the panel.
    s.studio.questions = DeviceQuestions(s.prefs, DeviceQuestionBundle("2.31.0", emptyList()))
    s.playOneKeyRound()
    assertNull(s.questionPanel)

    // 2. With a question bundled, turning the Settings switch off hides the panel and stops offering it.
    s.studio.questions = DeviceQuestions(
      s.prefs,
      DeviceQuestionBundle("2.31.0", listOf(DeviceQuestion(86, "Panel readable?", important = true))),
    )
    s.playOneKeyRound()
    assertTrue(s.questionPanel!!.shown)

    val pages = s.activity.findViewById<NavigationBarView>(R.id.nav)
    pages.selectedItemId = R.id.nav_settings
    s.clock.idle()
    assertFalse("leaving Practice hides the question panel", s.questionPanel!!.shown)

    val label = findViews<android.widget.TextView>(s.activity.findViewById(R.id.pageSettings))
      .single { it.text.toString() == s.activity.getString(R.string.pref_device_questions) }
    val row = generateSequence(label as View) { it.parent as? View }.first { it.isClickable }
    val toggle = row.findViewById<MaterialSwitch>(R.id.rowSwitch)
    assertTrue(toggle.isChecked)
    row.performClick()
    s.clock.idle()
    assertFalse(s.activity.studioHost().deviceQuestions())

    pages.selectedItemId = R.id.nav_practice
    s.clock.idle()
    s.playOneKeyRound()
    assertFalse("no panel offered while Settings switch is off", s.questionPanel!!.shown)

    // Re-enabling the switch offers the question again on the next round, and stopping mid-round on onStop() does not flash it.
    pages.selectedItemId = R.id.nav_settings
    s.clock.idle()
    row.performClick()
    s.clock.idle()
    assertTrue(s.activity.studioHost().deviceQuestions())
    pages.selectedItemId = R.id.nav_practice
    s.clock.idle()

    setField(s.activity, "roundLength", 5)
    s.click(R.id.btnStart)
    s.controller.pause().stop()
    assertFalse("stopping a round on app exit must not show the question panel", s.questionPanel!!.shown)

    s.controller.destroy()
  }

  private fun collectViews(v: View, out: MutableList<View>) {
    out += v
    if (v is android.view.ViewGroup) for (i in 0 until v.childCount) collectViews(v.getChildAt(i), out)
  }

  private inline fun <reified T : View> findViews(root: View): List<T> =
    mutableListOf<View>().apply { collectViews(root, this) }.filterIsInstance<T>()

  private fun captureLog(block: () -> Unit): String {
    val marker = "device-question-test-marker-${java.util.UUID.randomUUID()}"
    DiagLog.log("test", marker)
    block()
    return DiagLog.shared().text().substringAfterLast(marker)
  }
}

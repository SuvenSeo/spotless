/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.TrafficStats
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.myspoti.engine.R
import com.music.spotui.audio.OriginalAudio
import com.music.spotui.data.preferences.StrictLosslessPref
import com.music.spotui.di.LocalPlayer
import com.music.spotui.ui.components.currentLocalInput
import com.music.spotui.ui.feedback.Feedback
import com.music.spotui.ui.feedback.ImmersiveFeedbackHost
import com.music.spotui.ui.immersive.pages.ImmersiveLocalFilesScreen
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Uses genuine OS DocumentsUI grants and the production Local Files screen/player. The CI workflow
 * seeds only generated originals. No login, URI logging, network fixture, remote stream or APK upload. */
@RunWith(AndroidJUnit4::class)
class OriginalsPickerDeviceTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ui get() = inst.uiAutomation
    private fun <T> main(f: () -> T): T = java.util.concurrent.FutureTask<T> { f() }.also { inst.runOnMainSync(it) }.get()
    private fun eventually(label: String, seconds: Int = 15, check: () -> Boolean) {
        val deadline=SystemClock.elapsedRealtime()+seconds*1000L
        do { if (check()) return; SystemClock.sleep(90) } while (SystemClock.elapsedRealtime()<deadline)
        fail(label)
    }
    private fun record(s:String) = inst.sendStatus(2, Bundle().apply { putString("qa_case", s) })
    private fun docs(): AccessibilityNodeInfo? = ui.rootInActiveWindow?.takeIf {
        it.packageName?.toString() in setOf("com.android.documentsui", "com.google.android.documentsui")
    }
    private fun find(n: AccessibilityNodeInfo?, match: (AccessibilityNodeInfo)->Boolean): AccessibilityNodeInfo? {
        n ?: return null
        if(n.isVisibleToUser && match(n)) return n
        for(i in 0 until n.childCount) find(n.getChild(i), match)?.let { return it }
        return null
    }
    private fun clickNode(n: AccessibilityNodeInfo?): Boolean {
        var cur=n
        while(cur!=null) {
            if(cur.isClickable && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            cur=cur.parent
        }
        return false
    }
    private fun open() {
        val title=rule.activity.getString(R.string.local_original_open)
        rule.onNodeWithText(title).performScrollTo().performClick()
        eventually("Android did not open its local DocumentsUI picker") { docs()!=null }
    }
    private fun choose(name: String) {
        open()
        fun fileNode()=find(docs()){ it.text?.toString() in setOf(name, name.substringBeforeLast('.')) }
        if(fileNode()==null) {
            val menu=find(docs()){ it.contentDescription?.toString() in setOf("Show roots","Open navigation drawer","Show navigation drawer") }
            assertTrue("Could not open DocumentsUI roots", clickNode(menu))
            eventually("Could not find the generated QA provider") { clickNode(find(docs()){ it.text?.toString()=="Spotless QA originals" && it.isEnabled }) }
        }
        eventually("Synthetic file not selectable from the system picker: "+name) { clickNode(fileNode()) }
        eventually("Picker did not return to target activity") { docs()==null && ui.rootInActiveWindow?.packageName==rule.activity.packageName }
    }
    private fun confirmed(name: String, codec: String, rate: Int) {
        eventually("Selected track/decoder did not advance: "+name,25) {
            main {
                val t=LocalPlayer.current()
                val f=currentLocalInput()
                t?.title==name && t.uri.scheme=="content" && LocalPlayer.isPlaying() && LocalPlayer.position()>250L &&
                    LocalPlayer.upcoming().isEmpty() && f?.sampleRate==rate &&
                    (if(codec=="PCM") f.sampleMimeType=="audio/raw" else OriginalAudio.losslessCodec(f.sampleMimeType)==codec)
            }
        }
        val before=main { LocalPlayer.position() }
        eventually("Local player clock did not advance"){main { LocalPlayer.position()>before+200 }}
    }
    private fun rejected(oldId:Long) {
        val reason=rule.activity.getString(R.string.local_original_not_opened)
        eventually("No rejection feedback or wrong current item") { main {
            Feedback.current?.text==reason && LocalPlayer.current()?.id==oldId && LocalPlayer.isPlaying() &&
                LocalPlayer.upcoming().isEmpty()
        } }
    }
    @Test fun pickOriginalsAndRejectLossyWithoutReplacingCurrentQueue() {
        val context=rule.activity.applicationContext
        val network=context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        assertNull("QA requires offline emulator",network.activeNetwork)
        // -P QA installs debug and test without adb -g; originals need only the individual SAF grant.
        assertNotEquals(PackageManager.PERMISSION_GRANTED, context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE))
        // Target UID has no access until DocumentsUI delivers a single document grant.
        val fixtureUri = android.provider.DocumentsContract.buildDocumentUri("app.spotless.music.qa.originals.fixture", "QA16.flac")
        assertEquals(PackageManager.PERMISSION_DENIED,context.checkUriPermission(fixtureUri,Process.myPid(),Process.myUid(),android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION))
        rule.setContent {
            MaterialTheme { Box { ImmersiveLocalFilesScreen(rememberNavController()); ImmersiveFeedbackHost() } }
        }
        val uid=Process.myUid()
        val rx=TrafficStats.getUidRxBytes(uid)
        val tx=TrafficStats.getUidTxBytes(uid)
        try {
            main { StrictLosslessPref.setOnly(context,true) }
            choose("QA16.flac"); confirmed("QA16.flac","FLAC",44100)
            assertEquals(PackageManager.PERMISSION_GRANTED,context.checkUriPermission(fixtureUri,Process.myPid(),Process.myUid(),android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION))
            record("PASS flac16_documentsui_content_grant_no_library_permission_clock")
            val id=main { LocalPlayer.current()!!.id }
            main { LocalPlayer.seekTo(4000L) }
            eventually("Seek did not take effect") { main { LocalPlayer.position() in 3800L..16000L && LocalPlayer.current()?.id==id } }
            main { LocalPlayer.pause() }
            eventually("Paused selected format persisted") { main { !LocalPlayer.isPlaying() && currentLocalInput()==null } }
            main { LocalPlayer.resume() }; confirmed("QA16.flac","FLAC",44100)
            record("PASS seek_pause_resume_and_no_stale_format")
            open()
            assertTrue("System Back did not dismiss the picker", ui.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK))
            eventually("Cancel changed the current file") { docs()==null && main { LocalPlayer.current()?.id==id && LocalPlayer.isPlaying() } }
            record("PASS canceled_picker_preserves_queue")
            choose("QAAAC.m4a"); rejected(id)
            record("PASS strict_AAC_rejected_without_queue_replacement")
            choose("QAALAC.m4a"); rejected(id)
            record("PASS strict_ALAC_rejected_without_queue_replacement")
            choose("QABroken.flac"); rejected(id)
            record("PASS truncated_FLAC_rejected_without_queue_replacement")
            choose("QA24.flac"); confirmed("QA24.flac","FLAC",96000)
            val f24=main { currentLocalInput()!! }
            assertEquals(24,OriginalAudio.encodedBits(f24.sampleMimeType,f24.sampleRate,f24.channelCount,f24.initializationData))
            record("PASS flac24_96000_selected_input_and_native_playback")
            main { StrictLosslessPref.setOnly(context,false) }
            choose("QAWave.wav")
            eventually("PCM choice neither played nor safely rejected") { main { LocalPlayer.current()?.title=="QAWave.wav" || Feedback.current?.text==context.getString(R.string.local_original_not_opened) } }
            if(main { LocalPlayer.current()?.title=="QAWave.wav" }) { confirmed("QAWave.wav","PCM",44100);record("PASS decoded_PCM_WAV") }
            else { confirmed("QA24.flac","FLAC",96000); record("UNSUPPORTED PCM_WAV_on_this_Android_image") }
            val beforeAlac=main { LocalPlayer.current()!!.id }
            choose("QAALAC.m4a")
            eventually("ALAC choice neither played nor safely rejected") { main { LocalPlayer.current()?.title=="QAALAC.m4a" || Feedback.current?.text==context.getString(R.string.local_original_not_opened) } }
            if(main { LocalPlayer.current()?.title=="QAALAC.m4a" }) { confirmed("QAALAC.m4a","ALAC",44100);record("PASS decoded_ALAC") }
            else { rejected(beforeAlac);record("UNSUPPORTED ALAC_on_this_Android_image") }
            assertNotEquals(PackageManager.PERMISSION_GRANTED, context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE))
            assertNull(network.activeNetwork)
            if(rx>=0 && tx>=0) {
                assertEquals("Unexpected RX bytes for target UID",rx,TrafficStats.getUidRxBytes(uid))
                assertEquals("Unexpected TX bytes for target UID",tx,TrafficStats.getUidTxBytes(uid))
                record("PASS no_UID_network_bytes_during_local_flow")
            } else record("UNAVAILABLE Android_UID_traffic_counters; emulator_offline")
        } finally { main { LocalPlayer.stop(); StrictLosslessPref.setOnly(context,false) } }
    }
}

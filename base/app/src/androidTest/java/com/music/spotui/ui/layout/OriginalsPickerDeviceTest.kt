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
        fail(label+"; "+uiState())
    }
    private fun uiState(): String {
        val root=ui.rootInActiveWindow ?: return "no active window"
        val labels=linkedSetOf<String>()
        fun walk(n:AccessibilityNodeInfo, depth:Int) {
            if(depth>22 || labels.size>140) return
            if(n.isVisibleToUser) {
                val words=listOfNotNull(n.text?.toString(),n.contentDescription?.toString(),n.viewIdResourceName?.substringAfterLast('/'))
                    .filter { !it.contains("://") && !it.contains("/storage") }.joinToString("|").take(90)
                if(words.isNotBlank()) labels+=words
            }
            for(k in 0 until n.childCount) n.getChild(k)?.let { walk(it,depth+1) }
        }
        walk(root,0)
        return root.packageName.toString()+": "+labels.joinToString(", ").take(1600)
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
    private fun clickNode(n:AccessibilityNodeInfo?):Boolean {
        n ?: return false
        val rect=android.graphics.Rect()
        n.getBoundsInScreen(rect)
        if(rect.isEmpty || !n.isVisibleToUser) return false
        val t=SystemClock.uptimeMillis()
        fun event(action:Int,whenMs:Long):Boolean {
            val props=android.view.MotionEvent.PointerProperties().apply {
                id=0; toolType=android.view.MotionEvent.TOOL_TYPE_FINGER
            }
            val coords=android.view.MotionEvent.PointerCoords().apply {
                x=rect.exactCenterX(); y=rect.exactCenterY(); pressure=1f; size=1f
            }
            val e=android.view.MotionEvent.obtain(t,whenMs,action,1,arrayOf(props),arrayOf(coords),
                0,0,1f,1f,0,0,android.view.InputDevice.SOURCE_TOUCHSCREEN,0)
            return try { ui.injectInputEvent(e,true) } finally { e.recycle() }
        }
        if(!event(android.view.MotionEvent.ACTION_DOWN,t)) return false
        SystemClock.sleep(120)
        return event(android.view.MotionEvent.ACTION_UP,SystemClock.uptimeMillis())
    }
    private fun swipeUp():Boolean {
        val root=docs() ?: return false
        val rect=android.graphics.Rect(); root.getBoundsInScreen(rect)
        if(rect.isEmpty) return false
        val x=rect.exactCenterX(); val y0=rect.top+rect.height()*0.78f; val y1=rect.top+rect.height()*0.38f
        val t=SystemClock.uptimeMillis()
        fun event(action:Int,whenMs:Long,y:Float):Boolean {
            val props=android.view.MotionEvent.PointerProperties().apply {
                id=0; toolType=android.view.MotionEvent.TOOL_TYPE_FINGER
            }
            val coords=android.view.MotionEvent.PointerCoords().apply {
                this.x=x; this.y=y; pressure=1f; size=1f
            }
            val e=android.view.MotionEvent.obtain(t,whenMs,action,1,arrayOf(props),arrayOf(coords),
                0,0,1f,1f,0,0,android.view.InputDevice.SOURCE_TOUCHSCREEN,0)
            return try { ui.injectInputEvent(e,true) } finally { e.recycle() }
        }
        if(!event(android.view.MotionEvent.ACTION_DOWN,t,y0)) return false
        for(step in 1..8) {
            SystemClock.sleep(30)
            if(!event(android.view.MotionEvent.ACTION_MOVE,SystemClock.uptimeMillis(),y0+(y1-y0)*step/8f)) return false
        }
        SystemClock.sleep(60)
        return event(android.view.MotionEvent.ACTION_UP,SystemClock.uptimeMillis(),y1)
    }
    private fun open() {
        val title=rule.activity.getString(R.string.local_original_open)
        rule.onNodeWithText(title).performScrollTo().performClick()
        eventually("Android did not open its local DocumentsUI picker") { docs()!=null }
    }
    private fun choose(name:String) {
        open()
        fun row(label:String)=find(docs()){ n->
            val d=n.contentDescription?.toString().orEmpty()
            (n.text?.toString()==label || d==label || d.startsWith(label+", ")) && n.isEnabled
        }
        fun fileNode()=row(name) ?: row(name.substringBeforeLast('.'))
        var nextTap=0L
        var lastMenu=0L
        var selectedAt=0L
        // Navigate to the standalone fixture root first. The same files also appear in Downloads,
        // where a tap did not return a result on this image, so a row there is not accepted.
        // Never inject a result or grant a URI.
        fun inStandalone():Boolean = find(docs()){ n->
            n.text?.toString()=="Seeded audio originals" &&
                (n.viewIdResourceName?.endsWith("/breadcrumb_text")==true ||
                 n.viewIdResourceName?.endsWith("/directory_header")==true)
        } != null
        eventually("No generated row visible in standalone root: "+name,60) {
            if(inStandalone() && fileNode()!=null)return@eventually true
            val now=SystemClock.elapsedRealtime()
            if(now<nextTap)return@eventually false
            val root=docs()?:return@eventually false
            if(inStandalone()) {
                // The last grid row can sit below the fold with only its preview icon visible.
                if(swipeUp()) record("INFO scrolled_picker_for="+name)
                nextTap=now+1500; return@eventually false
            }
            val named=find(root){it.text?.toString()=="Seeded audio originals" && it.viewIdResourceName?.endsWith("/title")==true}
            if(named!=null && now-selectedAt>2500L && clickNode(named)){
                record("INFO tapped_real_system_root=standalone")
                selectedAt=now;nextTap=now+2500;return@eventually false
            }
            if(now-lastMenu>3500L){
                val menu=find(root){n->val d=n.contentDescription?.toString()?.lowercase().orEmpty()
                    d.contains("show roots")||d.contains("open navigation")||n.viewIdResourceName=="android:id/home"}
                if(menu!=null && clickNode(menu)){lastMenu=now;nextTap=now+1500L}
            }
            false
        }
        fun describe(n:AccessibilityNodeInfo?):String {
            n ?: return "null"
            val rect=android.graphics.Rect(); n.getBoundsInScreen(rect)
            var chain=""; var p:AccessibilityNodeInfo?=n; var hops=0
            while(p!=null && hops<14) {
                val r=android.graphics.Rect(); p.getBoundsInScreen(r)
                chain+=" ["+p.className+" click="+p.isClickable+" enabled="+p.isEnabled+" bounds="+r.toShortString()+"]"
                p=p.parent; hops++
            }
            return "class="+n.className+" text="+n.text+" desc="+n.contentDescription+
                " enabled="+n.isEnabled+" clickable="+n.isClickable+" bounds="+rect.toShortString()+" chain="+chain
        }
        fun returned()=docs()==null && ui.rootInActiveWindow?.packageName==rule.activity.packageName
        fun waitReturn(seconds:Int):Boolean {
            val deadline=SystemClock.elapsedRealtime()+seconds*1000L
            while(SystemClock.elapsedRealtime()<deadline) { if(returned()) return true; SystemClock.sleep(120) }
            return returned()
        }
        // Genuine user taps only, three ways, each recorded. No injected result or grant.
        var attempt=0
        while(attempt<3 && !returned()) {
            val node=fileNode()
            record("INFO tile_attempt="+attempt+" "+describe(node).take(700))
            check(node!=null) { "Document tile vanished before tap: "+name }
            val acted=when(attempt) {
                0 -> clickNode(node)
                1 -> {
                    var p:AccessibilityNodeInfo?=node; var done=false; var hops=0
                    while(p!=null && !done && hops<14) {
                        if(p.isClickable) done=p.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                        p=p.parent; hops++
                    }
                    done
                }
                else -> {
                    // Tap the centre of the whole tile, the largest ancestor that still
                    // looks like one grid item rather than the full directory list.
                    var p:AccessibilityNodeInfo?=node; var tile:AccessibilityNodeInfo?=node; var hops=0
                    while(p!=null && hops<14) {
                        val r=android.graphics.Rect(); p.getBoundsInScreen(r)
                        if(r.width() in 80..320 && r.height() in 80..320) tile=p
                        p=p.parent; hops++
                    }
                    record("INFO tile_centre "+describe(tile).take(400))
                    clickNode(tile ?: node)
                }
            }
            record("INFO tile_attempt="+attempt+" acted="+acted)
            if(waitReturn(8)) break
            record("INFO tile_attempt="+attempt+" still_in_picker "+uiState().take(700))
            attempt++
        }
        eventually("Picked tile did not return to production activity",10) { returned() }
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
        var seen=false
        eventually("No rejection feedback or wrong current item") { main {
            val feedback=Feedback.current?.text==reason
            if(feedback && !seen) {
                seen=true
                record("INFO rejection_state id="+LocalPlayer.current()?.id+" old="+oldId+
                    " title="+LocalPlayer.current()?.title+" playing="+LocalPlayer.isPlaying()+
                    " upcoming="+LocalPlayer.upcoming().size+" position="+LocalPlayer.position())
            }
            feedback && LocalPlayer.current()?.id==oldId && LocalPlayer.isPlaying() &&
                LocalPlayer.upcoming().isEmpty()
        } }
    }
    @Test fun pickOriginalsAndRejectLossyWithoutReplacingCurrentQueue() {
        val context=rule.activity.applicationContext
        ui.serviceInfo=ui.serviceInfo.apply { flags=flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS }
        val network=context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        assertNull("QA requires offline emulator",network.activeNetwork)
        // -P QA installs debug and test without adb -g; originals need only the individual SAF grant.
        assertNotEquals(PackageManager.PERMISSION_GRANTED, context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE))
        assertNotEquals(PackageManager.PERMISSION_GRANTED,context.checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO))
        val args=InstrumentationRegistry.getArguments()
        val mediaId=requireNotNull(args.getString("firstId")).toLong()
        assertNotEquals(requireNotNull(args.getString("fixtureUid")).toInt(),Process.myUid())
        fun doc(authority:String,id:String)=android.provider.DocumentsContract.buildDocumentUri(authority,id)
        val before=listOf(doc("com.android.providers.downloads.documents","msf:"+mediaId),doc("com.android.providers.downloads.documents",mediaId.toString()),
            doc("com.android.providers.downloads.documents","raw:/storage/emulated/0/Download/QA16.flac"),doc("com.android.providers.media.documents","audio:"+mediaId),
            doc("com.android.externalstorage.documents","primary:Download/QA16.flac"),doc("org.spotless.qa.origseed.documents","QA16.flac"))
        fun grant(u:android.net.Uri)=context.checkUriPermission(u,Process.myPid(),Process.myUid(),android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        before.forEach { assertEquals(PackageManager.PERMISSION_DENIED,grant(it)) }
        rule.setContent {
            MaterialTheme { Box { ImmersiveLocalFilesScreen(rememberNavController()); ImmersiveFeedbackHost() } }
        }
        val uid=Process.myUid()
        val rx=TrafficStats.getUidRxBytes(uid)
        val tx=TrafficStats.getUidTxBytes(uid)
        try {
            main { StrictLosslessPref.setOnly(context,true) }
            choose("QA16.flac"); confirmed("QA16.flac","FLAC",44100)
            val received=main { requireNotNull(LocalPlayer.current()).uri }
            assertTrue("The particular result grant was not checked before selecting",received in before)
            assertEquals(PackageManager.PERMISSION_GRANTED,grant(received))
            record("PASS predenied_individual_content_grant_after_real_touch_authority="+received.authority)
            record("PASS flac16_documentsui_content_grant_no_library_permission_clock")
            val id=main { LocalPlayer.current()!!.id }
            val preSeek=main { LocalPlayer.position() }; val seekTarget=preSeek+20_000L
            main { LocalPlayer.seekTo(seekTarget) }
            eventually("Seek did not take effect") { main { LocalPlayer.position() in (seekTarget-700L)..(seekTarget+7000L) && LocalPlayer.current()?.id==id } }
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
    /** Independent real platform decoder/player check with an app-owned MediaStore fixture. This
     * is deliberately NOT counted as an OS picker test and does not supply grants to the picker. */
    @Test fun productionInspectorAndPlayerOpenGeneratedMediaStoreOriginals() {
        val c=rule.activity.applicationContext
        val resolver=c.contentResolver
        val network=c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        assertNull(network.activeNetwork)
        assertNotEquals(PackageManager.PERMISSION_GRANTED,c.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE))
        val inserted=mutableListOf<android.net.Uri>()
        fun stage(name:String,mime:String):android.net.Uri {
            val values=android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME,name)
                put(android.provider.MediaStore.MediaColumns.MIME_TYPE,mime)
                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH,"Music/SpotlessQASynthetic/")
                put(android.provider.MediaStore.MediaColumns.IS_PENDING,1)
            }
            val u=requireNotNull(resolver.insert(android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,values))
            inserted+=u
            inst.context.assets.open("qa_originals/"+name).use { src -> requireNotNull(resolver.openOutputStream(u)).use { out->src.copyTo(out) } }
            resolver.update(u,android.content.ContentValues().apply {put(android.provider.MediaStore.MediaColumns.IS_PENDING,0)},null,null)
            return u
        }
        fun inspect(u:android.net.Uri,strict:Boolean)=kotlinx.coroutines.runBlocking { com.music.spotui.data.local.PickedOriginal.inspect(c,u,strict) }
        try {
            main { StrictLosslessPref.setOnly(c,true) }
            val fl=stage("QA16.flac","audio/flac")
            // Diagnose only generated media. Never log a filename/URI, a user location or credentials.
            resolver.openAssetFileDescriptor(fl,"r")!!.use { fd ->
                val e=android.media.MediaExtractor()
                try {
                    if(fd.declaredLength>=0) e.setDataSource(fd.fileDescriptor,fd.startOffset,fd.declaredLength) else e.setDataSource(fd.fileDescriptor)
                    val n=e.trackCount
                    if(n>0) {
                        e.selectTrack(0); val f=e.getTrackFormat(0)
                        val rate=f.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE); val ch=f.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT)
                        val raw=ByteArray(42); val bytes=android.system.Os.pread(fd.fileDescriptor,raw,0,raw.size,fd.startOffset)
                        val cfg=android.media.MediaFormat.createAudioFormat("audio/flac",rate,ch)
                        val available=android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).findDecoderForFormat(cfg)!=null
                        record("INFO synthetic FLAC track="+f.getString(android.media.MediaFormat.KEY_MIME)+" tracks="+n+" sampleSize="+e.sampleSize+" flags="+e.sampleFlags+" rate="+rate+" channels="+ch+" prefixBytes="+bytes+" parsedBits="+OriginalAudio.encodedBits("audio/flac",rate,ch,listOf(raw))+" decoderAvailable="+available)
                    } else record("INFO synthetic FLAC platform extractor reported zero tracks")
                } finally {e.release()}
            }
            val t=assertNotNullAndGet(inspect(fl,true),"Android rejected generated MediaStore FLAC 16/44.1")
            main { LocalPlayer.playPickedOriginal(t) }
            confirmed(t.title,"FLAC",44100)
            record("PASS separate_MediaStore_production_inspector_and_player_FLAC16")
            val start=main { LocalPlayer.position() };val target=start+20_000L
            main { LocalPlayer.seekTo(target) }
            eventually("Independent native seek failed"){main { LocalPlayer.position() in (target-700L)..(target+7000L) }}
            main { LocalPlayer.pause() }
            eventually("Independent native pause leaked input format"){ main { !LocalPlayer.isPlaying() && currentLocalInput()==null }}
            main { LocalPlayer.resume() }; confirmed(t.title,"FLAC",44100)
            record("PASS separate_MediaStore_seek_pause_resume_stale_state")
            val aac=stage("QAAAC.m4a","audio/mp4")
            val alac=stage("QAALAC.m4a","audio/mp4")
            val broken=stage("QABroken.flac","audio/flac")
            assertNull(inspect(aac,false)); assertNull(inspect(aac,true));assertNull(inspect(alac,true));assertNull(inspect(broken,true))
            assertEquals(t.id,main{ LocalPlayer.current()?.id });assertTrue(main{LocalPlayer.isPlaying()})
            record("PASS separate_MediaStore_inspector_AAC_malformed_and_strict_ALAC_with_queue_unchanged")
            val next=assertNotNullAndGet(inspect(stage("QA24.flac","audio/flac"),true),"Android rejected generated MediaStore FLAC 24/96")
            main { LocalPlayer.playPickedOriginal(next) };confirmed(next.title,"FLAC",96000)
            val f=main{currentLocalInput()!!}
            assertEquals(24,OriginalAudio.encodedBits(f.sampleMimeType,f.sampleRate,f.channelCount,f.initializationData))
            record("PASS separate_MediaStore_current_FLAC24_96000_and_24_encoded_bits")
            main { StrictLosslessPref.setOnly(c,false) }
            val pcm=inspect(stage("QAWave.wav","audio/wav"),false)
            if(pcm==null) record("UNSUPPORTED separate_MediaStore_PCM_prep_on_image")
            else {main {LocalPlayer.playPickedOriginal(pcm)};confirmed(pcm.title,"PCM",44100);record("PASS separate_MediaStore_native_PCM")}
            val al=inspect(alac,false)
            if(al==null) record("UNSUPPORTED separate_MediaStore_ALAC_prep_on_image")
            else {main {LocalPlayer.playPickedOriginal(al)};confirmed(al.title,"ALAC",44100);record("PASS separate_MediaStore_native_ALAC")}
        } finally {
            main{LocalPlayer.stop();StrictLosslessPref.setOnly(c,false)}
            inserted.forEach { resolver.delete(it,null,null) }
        }
    }
    private fun <T:Any> assertNotNullAndGet(value:T?,label:String):T { assertNotNull(label,value);return requireNotNull(value) }

}

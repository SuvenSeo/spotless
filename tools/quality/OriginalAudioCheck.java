/* SPDX-License-Identifier: GPL-3.0-only */
import com.music.spotui.audio.OriginalAudio;
import java.nio.file.*;
import java.util.*;

/** Host entry point: the real Android app's format decision logic, not a reimplementation. */
class OriginalAudioCheck {
    static int passed;
    static void eq(Object expected,Object actual,String what) {
        if (!Objects.equals(expected,actual)) throw new AssertionError(what+": "+actual+" != "+expected);
        passed++;
    }
    static int read(String mime,int rate,int ch,byte[] b) {
        return OriginalAudio.encodedBits(mime,rate,ch,Collections.singletonList(b));
    }
    public static void main(String[] argv) throws Exception {
        Path root=Paths.get(argv[0]);
        byte[] fl16=Files.readAllBytes(root.resolve("fl16")), fl24=Files.readAllBytes(root.resolve("fl24"));
        byte[] al16=Files.readAllBytes(root.resolve("al16")), al24=Files.readAllBytes(root.resolve("al24"));
        eq(16,read("audio/flac",44100,2,fl16),"real 16/44.1 FLAC");
        eq(24,read("audio/flac",96000,2,fl24),"real 24/96 FLAC");
        eq(16,read("audio/alac",44100,2,al16),"real 16/44.1 ALAC atom");
        eq(24,read("audio/alac",96000,2,Arrays.copyOfRange(al24,12,36)),"real bare ALAC config");
        eq(0,read("audio/alac",44100,2,al24),"contradictory ALAC rate");
        eq(0,read("audio/flac",96000,1,fl24),"contradictory FLAC channels");
        eq(0,read("audio/mp4a-latm",96000,2,fl24),"AAC with lossless-looking config");
        eq(0,read("audio/raw",96000,2,fl24),"PCM output not encoded FLAC");
        eq(0,read("audio/flac; name=hi-res",96000,2,"<html>error</html>".getBytes()),"HTML");
        for(int n=0;n<42;n++) eq(0,read("audio/flac",44100,2,Arrays.copyOf(fl16,n)),"truncated FLAC "+n);
        for(int n=0;n<24;n++) eq(0,read("audio/alac",96000,2,Arrays.copyOf(al24,n)),"truncated ALAC "+n);
        byte[] b=fl24.clone(); b[4]=3; eq(0,read("audio/flac",96000,2,b),"incorrect block type");
        b=fl24.clone(); b[7]=33; eq(0,read("audio/flac",96000,2,b),"incorrect block length");
        b=fl24.clone(); b[8]=b[9]=0; eq(0,read("audio/flac",96000,2,b),"impossible block sizes");
        b=al24.clone(); b[8]=1; eq(0,read("audio/alac",96000,2,b),"ALAC atom flags");
        eq(0,read("audio/alac",96000,2,new byte[24]),"zeroed ALAC cookie");
        eq(0,OriginalAudio.encodedBits("audio/flac",44100,2,List.of(fl16,fl24)),"ambiguous configurations");
        eq("FLAC",OriginalAudio.losslessCodec(" Audio/X-FLAC ; params=x"),"FLAC alias");
        eq("ALAC",OriginalAudio.losslessCodec("audio/x-alac"),"ALAC alias");
        for(String wrong:new String[]{null,"","audio/mp4;name=Hi-Res_FLAC.m4a","audio/mp3","audio/opus","audio/wav","flac","audio/raw"}) {
            eq(null,OriginalAudio.losslessCodec(wrong),"not positive codec: "+wrong);
            eq(false,OriginalAudio.canOpen(wrong,false,false),"no original: "+wrong);
            eq(false,OriginalAudio.canOpen(wrong,false,true),"strict rejection: "+wrong);
        }
        eq(true,OriginalAudio.canOpen("audio/flac",false,true),"strict FLAC");
        eq(true,OriginalAudio.canOpen("audio/x-flac",false,false),"FLAC alias accepted");
        eq(true,OriginalAudio.canOpen("audio/alac",false,false),"ALAC original");
        eq(false,OriginalAudio.canOpen("audio/alac",false,true),"ALAC is not FLAC");
        eq(true,OriginalAudio.canOpen("audio/raw",true,false),"identified PCM");
        eq(false,OriginalAudio.canOpen("audio/raw",true,true),"PCM is not FLAC");
        // Android 11's FLAC extractor returns PCM track MIME even for actual FLAC input.
        eq("audio/flac",OriginalAudio.preflightMime("audio/raw",false,true,44100,2,fl16),"API30 decoded track with corroborated FLAC 16/44.1");
        eq("audio/flac",OriginalAudio.preflightMime("audio/raw",false,true,96000,2,fl24),"API30 decoded track with corroborated FLAC 24/96");
        eq(null,OriginalAudio.preflightMime("audio/raw",true,true,48000,2,fl16),"mismatched decoded rate");
        eq(null,OriginalAudio.preflightMime("audio/raw",true,false,44100,1,fl16),"mismatched FLAC may not downgrade into PCM");
        eq(null,OriginalAudio.preflightMime("audio/raw",true,true,44100,2,null),"unverified PCM is not FLAC");
        eq(null,OriginalAudio.preflightMime("audio/raw",true,true,-1,2,fl16),"unknown rate cannot corroborate source");
        eq(null,OriginalAudio.preflightMime("audio/raw",true,true,44100,0,fl16),"unknown channels cannot corroborate source");
        eq(null,OriginalAudio.preflightMime("audio/mp4a-latm",false,true,44100,2,fl16),"bytes cannot promote lossy selected track");
        eq(null,OriginalAudio.preflightMime("audio/raw",true,true,44100,2,Arrays.copyOf(fl16,18)),"truncated source header cannot pass");
        eq(null,OriginalAudio.preflightMime("audio/raw",true,false,44100,2,null),"raw without container proof is not PCM");
        byte[] wave=new byte[44]; System.arraycopy("RIFF".getBytes(),0,wave,0,4); System.arraycopy("WAVE".getBytes(),0,wave,8,4);
        eq("audio/raw",OriginalAudio.preflightMime("audio/raw",true,false,44100,2,wave),"RIFF WAVE container proves PCM");
        eq(null,OriginalAudio.preflightMime("audio/raw",true,true,44100,2,wave),"WAVE PCM is not FLAC");
        byte[] aiff=new byte[44]; System.arraycopy("FORM".getBytes(),0,aiff,0,4); System.arraycopy("AIFF".getBytes(),0,aiff,8,4);
        eq(null,OriginalAudio.preflightMime("audio/raw",true,false,44100,2,aiff),"AIFF raw is not proven playable PCM");
        eq("audio/flac",OriginalAudio.preflightMime("audio/flac",false,true,44100,2,null),"direct encoded format unaffected");
        System.out.println(passed+" production format/negative checks passed");
    }
}

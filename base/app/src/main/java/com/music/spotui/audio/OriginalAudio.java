// SPDX-License-Identifier: GPL-3.0-only
package com.music.spotui.audio;

import java.util.List;
import java.util.Locale;

/** Decoder INPUT evidence. Neither a filename nor the output route proves a master. */
public final class OriginalAudio {
    private OriginalAudio() {}
    public static String losslessCodec(String mime) {
        String s = mime == null ? "" : mime.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        if (s.equals("audio/flac") || s.equals("audio/x-flac")) return "FLAC";
        if (s.equals("audio/alac") || s.equals("audio/x-alac")) return "ALAC";
        return null;
    }
    /** Explicit open-original action; do not use a WAV filename or container as evidence for PCM. */
    public static boolean canOpen(String mime, boolean confirmedPcm, boolean flacOnly) {
        String codec=losslessCodec(mime);
        return flacOnly ? "FLAC".equals(codec) : codec!=null || (confirmedPcm && "audio/raw".equalsIgnoreCase(mime));
    }
    /** Android 11 may decode FLAC inside MediaExtractor. Raw track output alone cannot prove FLAC.
     * Used only by the local document preflight after it successfully selects a real audio sample. */
    public static String preflightMime(String trackMime, boolean confirmedPcm, boolean flacOnly, int rate, int channels, byte[] prefix) {
        if ("audio/raw".equals(trackMime)) {
            // Raw extractor output proves nothing by itself: Android 11 decodes FLAC to raw, and
            // other PCM containers Media3 cannot open also arrive raw. Require container proof
            // from the file prefix: native FLAC, or a RIFF/RF64 WAVE container for PCM.
            if (rate<8000 || rate>384000 || channels<=0 || channels>8) return null;
            if (prefix!=null && prefix.length>=4 && be32(prefix,0)==0x664c6143L) {
                if (encodedBits("audio/flac",rate,channels,
                        java.util.Collections.singletonList(prefix))<=0) return null;
                return "audio/flac";
            }
            boolean wave = prefix!=null && prefix.length>=12 &&
                    (be32(prefix,0)==0x52494646L || be32(prefix,0)==0x52463634L) && be32(prefix,8)==0x57415645L;
            if (wave && confirmedPcm && !flacOnly) return "audio/raw";
            return null;
        }
        return canOpen(trackMime, confirmedPcm, flacOnly) ? trackMime : null;
    }
    private static int u(byte[] a,int i) {return a[i]&255;}
    private static long be32(byte[] a,int i) {return ((long)u(a,i)<<24)|(u(a,i+1)<<16)|(u(a,i+2)<<8)|u(a,i+3);}
    /** Bounded read from Media3 initialization data for this selected stream, no I/O. Zero is unknown. */
    public static int encodedBits(String mime,int hz,int channels,List<byte[]> init) {
        String codec=losslessCodec(mime);
        if(codec==null || init==null || init.size()!=1) return 0;
        byte[] a=init.get(0);
        if(a==null) return 0;
        int bits,n,rate;
        if(codec.equals("FLAC")) {
            // RFC 9639 §8.2: Media3's native fLaC marker followed by a 34-byte STREAMINFO block.
            if(a.length<42 || be32(a,0)!=0x664c6143L || (u(a,4)&127)!=0 || u(a,5)!=0 || u(a,6)!=0 || u(a,7)!=34) return 0;
            int min=u(a,8)*256+u(a,9), max=u(a,10)*256+u(a,11);
            if(min<16 || max<min) return 0;
            rate=(u(a,18)<<12)|(u(a,19)<<4)|(u(a,20)>>4);
            n=((u(a,20)>>1)&7)+1;
            bits=(((u(a,20)&1)<<4)|(u(a,21)>>4))+1;
            if(bits<4 || bits>32) return 0;
        } else {
            // ALACSpecificConfig, bare as Media3 supplies it or in Apple's version-0 full atom.
            int o;
            if(a.length==24) o=0;
            else if(a.length==36 && be32(a,0)==36 && be32(a,4)==0x616c6163L && be32(a,8)==0) o=12;
            else return 0;
            long r=be32(a,o+20);
            if(r==0 || r>Integer.MAX_VALUE || be32(a,o)==0 || u(a,o+4)!=0) return 0;
            bits=u(a,o+5); n=u(a,o+9); rate=(int)r;
            if((bits!=16 && bits!=20 && bits!=24 && bits!=32)||n<1||n>8) return 0;
        }
        return rate>0 && hz==rate && channels==n ? bits : 0;
    }
}

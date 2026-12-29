package dev.laqta.edit;

import java.util.Locale;

/** Voice changers. */
public enum Voice {
    NONE(""),
    CHIPMUNK(pitch(1.6)),
    HELIUM(pitch(1.35)),
    BABY(pitch(1.85) + ",highpass=f=250"),
    GIRL(pitch(1.2) + ",equalizer=f=3200:t=q:w=1:g=3"),
    MAN(pitch(0.84) + ",equalizer=f=160:t=q:w=1:g=3"),
    DEEP(pitch(0.7)),
    GIANT(pitch(0.6) + ",aecho=0.9:0.6:60|90:0.25|0.15,equalizer=f=90:t=q:w=1:g=5"),
    MONSTER(pitch(0.62) + ",chorus=0.7:0.8:35|50:0.4|0.32:0.6|0.9:2|2.6,acrusher=bits=10:samples=2:mix=0.4"),
    DEMON(pitch(0.52) + ",tremolo=f=28:d=0.5,aecho=0.9:0.7:35|80:0.45|0.25"),
    ZOMBIE(pitch(0.72) + ",vibrato=f=5:d=0.45,lowpass=f=2600,acrusher=bits=9:samples=3:mix=0.35"),
    ROBOT("afftfilt=real='hypot(re,im)':imag='0':win_size=1024:overlap=0.75"),
    CYBORG("aecho=0.8:0.85:12:0.6,tremolo=f=48:d=0.6," + pitch(0.92)),
    ALIEN(pitch(1.28) + ",vibrato=f=8:d=0.75,aphaser=type=t:speed=1.6:decay=0.5"),
    GHOST("vibrato=f=4:d=0.35,aecho=0.7:0.8:140|290|470:0.5|0.35|0.22,highpass=f=220"),
    WHISPER("afftfilt=real='hypot(re,im)*cos((random(0)*2-1)*PI)':imag='hypot(re,im)*sin((random(1)*2-1)*PI)':win_size=256:overlap=0.8,highpass=f=400,volume=1.8"),
    PHONE("highpass=f=420,lowpass=f=3200,acompressor=threshold=0.08:ratio=6:makeup=3"),
    WALKIE_TALKIE("highpass=f=520,lowpass=f=2700,acrusher=bits=7:samples=5:mix=0.55,volume=1.4"),
    MEGAPHONE("highpass=f=500,lowpass=f=3800,acrusher=bits=8:samples=2:mix=0.5,aecho=0.8:0.7:22:0.35,volume=1.5"),
    OLD_RADIO("highpass=f=350,lowpass=f=2400,vibrato=f=0.8:d=0.12,acrusher=bits=8:samples=4:mix=0.4"),
    UNDERWATER("lowpass=f=520,vibrato=f=2.2:d=0.4,volume=2"),
    ECHO("aecho=0.8:0.8:320|640:0.45|0.22"),
    CAVE("aecho=0.8:0.75:70|130|210|330:0.45|0.36|0.27|0.18,lowpass=f=5000"),
    STADIUM("aecho=0.8:0.8:45|110|260|520:0.4|0.32|0.25|0.18"),
    CROWD("chorus=0.6:0.9:40|58|75:0.42|0.36|0.3:0.35|0.5|0.4:2.4|3|2.1"),
    SHAKY("tremolo=f=9:d=0.85"),
    DRUNK("vibrato=f=1.3:d=0.9," + pitch(0.93)),
    EIGHT_BIT("acrusher=bits=4:samples=14:mix=1:aa=0");

    /** Removes noise from a voice with a small trained network, closes the microphone between words, then evens out how loud it is. The file sits in FFmpeg's own folder. */
    public static final String CLEAN = "highpass=f=80,arnndn=m=" + dev.laqta.core.FFmpeg.VOICE_MODEL
            + ",agate=threshold=0.009:ratio=4:range=0.05:attack=3:release=260:detection=rms,deesser=i=0.3,acompressor=threshold=0.07:ratio=3:attack=6:release=180:makeup=2.2,alimiter=limit=0.93:level=0";

    final String filter;

    Voice(String filter) { this.filter = filter; }

    /** Changes how high the voice is without changing how fast it talks. */
    private static String pitch(double factor) {
        return String.format(Locale.ROOT, "asetrate=%d,aresample=48000,atempo=%.5f", Math.round(48000 * factor), 1 / factor);
    }
}

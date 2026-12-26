package io.github.lexlavelock.vorax;

import static io.github.lexlavelock.vorax.Hunter.*;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

/** Inspect the encoded recordings, including their true sample counts and pitch. */
public final class VoiceCheck {
    private static final Path BANK=Path.of("src/main/resources/assets/vorax/sounds");

    private static void require(boolean ok,String reason){
        if(!ok)throw new AssertionError(reason);
    }
    private static double ticks(String name,float pitch)throws IOException{
        byte[] bytes=Files.readAllBytes(BANK.resolve(name+".ogg"));
        ByteBuffer data=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int rate=0,pos=0;
        long samples=0;
        while(pos<bytes.length){
            require(data.getInt(pos)==0x5367674f,"Missing Ogg page for "+name);
            int parts=Byte.toUnsignedInt(bytes[pos+26]);
            int payload=pos+27+parts, length=0;
            for(int i=0;i<parts;i++)length+=Byte.toUnsignedInt(bytes[pos+27+i]);
            if(pos==0){
                require(bytes[payload+11]==1,"Non-positional source "+name);
                rate=data.getInt(payload+12);
            }
            samples=data.getLong(pos+6);
            pos=payload+length;
        }
        require(pos==bytes.length&&rate>0&&samples>0,"Short Ogg file "+name);
        return samples*20d/(rate*(double)pitch);
    }
    private static void check(int cue,float pitch,String... names)throws IOException{
        for(String name:names){
            double duration=ticks(name,pitch);
            require(duration<=VocalTiming.duration(cue)+.001,name+" exceeds its playback window at "+pitch);
            require(VoiceLevels.forClip(name).length()>=Math.floor(duration*pitch),
                "Missing jaw envelope for "+name);
        }
    }
    public static void main(String[] args)throws IOException{
        check(CHASE,1,"chase_1","chase_2","chase_3","chase_4");
        check(ROAR_CUE,1,"cry0","cry1");
        check(SCREAM,1,"scream0");
        check(BREACH_CUE,.72f,"scream0");
        check(SHRIEK,1,"pounce0","pounce1");
        check(GROWL,1,"grip0","grip1","grip2","grip3","grip4");
        check(ANGER,1,"rage0","rage1");
        check(SNARL,1,"snarl0");
        check(INHALE,1,"breath0","breath1");
        check(SNIFF_CUE,1,"sniff0");
        check(MOAN,1,"echo0");
        check(GROWLING,1,"growling0");
        check(MUTTER,.87f,"mutter0");
        check(NEARBY,.62f,"nearby0","nearby1");
        check(SNATCH,1,"snap0");
        check(THROW,1,"cast0");
        var pain=VoiceLevels.forClip("hurt0");
        double nativeTicks=ticks("hurt0",1);
        require(Math.abs(nativeTicks-7.8)<.001&&pain.length()==Math.ceil(nativeTicks)+1,
            "Injury recording or measured jaw no longer matches the short cry");
        for(int i=0;i<=100;i++){
            float pitch=VocalTiming.hurtPitch(i/100f,1,40);
            for(int j=0;j<=100;j++){
                float next=VocalTiming.hurtPitch(j/100f,pitch,10);
                require(next>=.86f&&next<=.96f&&Math.abs(pitch-next)>.0239f,"Repeated pitch or rate out of range");
            }
            require(pitch>=.86f&&pitch<=.96f&&nativeTicks/pitch<VocalTiming.HURT_GAP&&VocalTiming.HURT_GAP<=10,
                "Hurt repeats before the pitched cry finishes");
            long expected=(long)Math.ceil(nativeTicks*50_000_000d/pitch);
            require(VocalTiming.hurtNanos(pitch)==expected&&expected>350_000_000L&&expected<500_000_000L,
                "Client catch-up can truncate or duplicate an injury");
            require(VoiceLevels.at(pain,VocalTiming.HURT_GAP*pitch)==0,"Hurt jaw still open on next hit");
        }
        for(int elapsed=0;elapsed<=10;elapsed++){
            for(int cue:new int[]{CHASE,SCREAM,ROAR_CUE})
                require(VocalTiming.waitForHit(cue,elapsed)==(elapsed<5),"Provoked call masks the hit or stalls");
            for(int cue:new int[]{BREACH_CUE,SHRIEK,SNATCH,THROW})
                require(!VocalTiming.waitForHit(cue,elapsed),"Delayed a timed gesture");
        }
        var calls=new VocalTiming();
        for(int t=0;t<48;t++)require(calls.start(t,SNIFF_CUE)==(t%16==0),"Sniff count");
        require(calls.start(48,NEARBY)&&calls.start(70,CHASE),"Delayed charge after a breath");
        require(calls.start(71,SNATCH)&&calls.start(87,THROW),"Suppressed contact");
        for(int t=72;t<210;t++)
            for(int cue:new int[]{GROWL,SNARL,ANGER,CHASE,SCREAM,INHALE})
                require(!calls.start(t,cue),"Interrupted hunt at "+t);
        require(calls.start(210,CHASE),"Missed the next call");
        require(!calls.start(307,SHRIEK)&&calls.start(310,SHRIEK),"Early leap handoff");
        require(calls.start(312,BREACH_CUE),"Breach failed");
        for(int t=313;t<440;t++)require(!calls.start(t,SHRIEK)&&!calls.start(t,CHASE),"Breach cut short");
        require(calls.start(440,CHASE),"Voice stayed locked after breach");
        System.out.println("Checked vocal durations, hurt pitch, three sniffs, chase, grip, leap and breach overlaps.");
    }
}

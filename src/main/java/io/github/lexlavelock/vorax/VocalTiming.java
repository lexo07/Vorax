package io.github.lexlavelock.vorax;

import static io.github.lexlavelock.vorax.Hunter.*;

/** One voice per hunter. Short contact effects have separate event slots. */
final class VocalTiming {
    // The complete .390 s injury lasts 9.07 ticks at the lowest pitch.
    static final int HURT_GAP=10;
    static final float HURT_MIN=.86f,HURT_MAX=.96f;
    private static final float PITCH_STEP=.024f;
    static float hurtPitch(float roll,float previous,int elapsed){
        if(elapsed>=40)return HURT_MIN+(HURT_MAX-HURT_MIN)*roll;
        // One random draw, excluding the previous pitch and its immediate neighbours.
        float left=Math.max(0,previous-PITCH_STEP-HURT_MIN);
        float right=Math.max(0,HURT_MAX-previous-PITCH_STEP);
        float at=roll*(left+right);
        return (right==0||at<left)?HURT_MIN+at:HURT_MAX-(left+right-at);
    }
    // Several server ticks can reach a client in a single render frame.
    // Compare the last recording's actual duration with the audio clock.
    static long hurtNanos(float pitch){return (long)Math.ceil(390_000_000d/pitch);}
    static boolean waitForHit(int cue,int elapsed){
        // A provoking hit can arrive a tick ahead of the chase call. Keep
        // its initial snarl clear. Contact, leap and breach cues stay exact.
        return elapsed<5&&(cue==CHASE||cue==SCREAM||cue==ROAR_CUE);
    }
    private int end,commitment,priority,previous;

    static boolean contact(int cue){
        return cue==SNATCH||cue==THROW;
    }
    static boolean shout(int cue){
        return switch(cue){
            case CHASE,SHRIEK,SCREAM,ROAR_CUE,BREACH_CUE -> true;
            default -> false;
        };
    }
    // Longest packaged take, at its actual playback pitch, in game ticks.
    // Keep the server independent of client resources and audio devices.
    static int duration(int cue){
        return switch(cue){
            case CHASE -> 140;
            case ROAR_CUE -> 76;
            case SCREAM -> 91;
            case BREACH_CUE -> 128;
            case SHRIEK -> 57;
            case SNIFF_CUE -> BREATH_TICKS;
            case GROWL -> 51;
            case ANGER -> 88;
            case SNARL -> 100;
            case INHALE -> 32;
            case MOAN -> 60;
            case NEARBY -> 157;
            case MUTTER -> 103;
            case GROWLING -> 111;
            case SNATCH -> 16;
            case THROW -> 19;
            default -> throw new IllegalArgumentException("Unrecognized Vorax cue "+cue);
        };
    }
    boolean start(int now,int cue){
        if(contact(cue))return true;
        int rank=cue==BREACH_CUE?4:shout(cue)?3:
            cue==GROWL||cue==ANGER||cue==SNARL?2:1;
        // An attack can lead out of a breath. A second scream or a
        // grunt cannot talk over the first. A leap at the very end of
        // a chase call can overlap the quiet reverb on that recording.
        if(now<end){
            boolean tail=previous==CHASE&&now>=commitment&&cue==SHRIEK;
            if(!tail&&rank<=priority)return false;
        }
        priority=rank;previous=cue;
        end=now+duration(cue);
        commitment=cue==CHASE?now+99:end;
        return true;
    }
}

package io.github.lexlavelock.vorax;

/** A full-height wall ending at a walkable lip. The collision hull, the
 * animated limbs and their material sounds all use this same clock. */
final class Mantle {
    static final int FIRST=5, SECOND=14, DRIVE=19, CLEAR=27, KNEE=33, ACROSS=39;
    static final int HEEL=40, RELEASE=44, FINISH=53;
    static final float STRIDE=2.46f;

    private Mantle(){}

    // Work modulo a stride in double precision before passing the phase
    // to the renderer. A paused or blocked body cannot run its arms on.
    static float wallPhase(double height,int side){
        double turns=height/STRIDE+(side==0?0:.5);
        return (float)(turns-Math.floor(turns));
    }
    static double drive(float phase){
        // Load, pull, ease off for the other hand. Each catches half
        // a cycle from the last, while the opposite knee comes through.
        double progress=2*phase-Math.floor(2*phase);
        return .71+.59*blend((float)progress,0,.43f)*(1-blend((float)progress,.46f,1));
    }
    static float blend(float t,float from,float to){
        float u=Math.clamp((t-from)/(to-from),0f,1f);
        return u*u*(3-2*u);
    }

    // Each loaded arm moves the server body. Let the first shoulder
    // settle before committing to the far reach. Do not pull through a
    // corner: the whole hull clears the face before it goes forward.
    static float pull(float t){return blend(t,FIRST+1,SECOND-3);}
    // Let the second elbow buckle under the catch. The feet do not
    // advance during that load or until the heel has taken the weight.
    static float load(float t){return blend(t,SECOND-3,DRIVE-1)*(1-blend(t,DRIVE,CLEAR-2));}
    static float push(float t){return blend(t,DRIVE,CLEAR);}
    static float rise(float t){return .32f*pull(t)+.68f*push(t);}
    static float across(float t){
        return .48f*blend(t,CLEAR,KNEE)+.52f*blend(t,KNEE+1,ACROSS);
    }
    static float pitch(float t){return .22f*pull(t)+.78f*blend(t,DRIVE,ACROSS-2);}
    static float reachTime(float t,boolean first){
        return first?blend(t,0,FIRST):blend(t,FIRST+2,SECOND);
    }
    static float palm(float t,boolean first){
        float off=first?KNEE+1:RELEASE;
        return reachTime(t,first)*(1-blend(t,off,off+4));
    }
    static float step(float t,boolean first){
        return first?blend(t,DRIVE+1,KNEE):blend(t,CLEAR,HEEL);
    }
    static final int LEFT=8, RIGHT=16;
    static int sideBit(int sign){return sign<0?LEFT:RIGHT;}
    static float reach(boolean first,boolean wide){
        return wide?(first?.395f:.265f):(first?.50f:.207f);
    }
    static float width(boolean first,boolean wide){
        // A clear shelf leaves 1.21 blocks between the inside edges of
        // the palms. Keep the entire pad on rock even on a single post.
        return wide?(first?.807f:.74f):.312f;
    }
    static float toeLane(boolean first,boolean wide){
        // A missing side puts the supporting hand directly in the
        // normal path of the knee. Come through inside that wrist.
        return first?(wide?.26f:-.016f):.31f;
    }
    static int touch(int limb,boolean first){
        return limb>=2?(first?FIRST:SECOND):(first?KNEE:HEEL);
    }
}

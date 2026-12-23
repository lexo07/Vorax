package io.github.lexlavelock.vorax;

import java.util.SplittableRandom;

/** Upper-body gestures over the standing rig. Both feet keep their existing contacts. */
final class RestPose {
    private final SplittableRandom random;
    private int pose;
    private float age, length, speed, blend;
    int side;
    float ear, bow, focus, weight, sink, shoulder, reach, twist, hand;

    RestPose(long seed) {
        random=new SplittableRandom(seed);
        pose=random.nextInt(3);
        next();
    }

    private void next() {
        pose=(pose+1+random.nextInt(2))%3;
        side=random.nextBoolean()?1:-1;
        age=0;
        speed=.82f+.34f*random.nextFloat();
        length=66+random.nextInt(32);
    }

    // Each joint arrives and lets go at its own time, with a quiet interval between poses.
    private float beat(float start,float rise,float release,float fall) {
        return blend*Stride.ease((age-start)/rise)*Stride.ease((release+fall-age)/fall);
    }

    void update(float dt,boolean free,float room) {
        float target=free?Stride.ease((room-.56f)/.44f):0;
        blend+=Math.clamp(target-blend,-dt*.18f,dt*.12f);
        if(blend==0){age=0;returnToRest();return;}
        age+=dt*speed;
        if(age>=length)next();
        float head=beat(0,8,33,12), load=beat(5,17,40,19);
        float ribs=beat(10,16,38,17), wrist=beat(15,16,39,21);
        focus=head;
        switch(pose) {
            case 0 -> { // Cock the head, then turn one shoulder under it.
                ear=.42f*side*head; bow=-.105f*head;
                weight=.16f*side*load; sink=.095f*load;
                shoulder=side*ribs; twist=-.27f*side*ribs; reach=.055f*ribs;
                hand=.70f*wrist;
            }
            case 1 -> { // Sink over a bent knee. The wrist stays loose on the way back up.
                ear=-.19f*side*head; bow=.23f*head;
                weight=-.11f*side*load; sink=.31f*load;
                shoulder=.63f*side*ribs; twist=-.19f*side*ribs; reach=.22f*ribs;
                hand=.39f*wrist;
            }
            default -> { // Short recoil and a long, uneven release.
                float recoil=beat(3,5,15,26);
                ear=-.31f*side*head; bow=-.22f*recoil;
                weight=.115f*side*load; sink=.105f*recoil;
                shoulder=side*recoil; twist=-.36f*side*recoil; reach=-.12f*recoil;
                hand=beat(6,8,19,29);
            }
        }
    }

    private void returnToRest() {
        ear=bow=focus=weight=sink=shoulder=reach=twist=hand=0;
    }
}

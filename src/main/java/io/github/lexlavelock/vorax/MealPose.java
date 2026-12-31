package io.github.lexlavelock.vorax;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Both hands brace the carcass while the hips counter the pull of the jaw. */
final class MealPose {
    float weight,press,open,pull,side,crush;
    double reach,height,lateral;
    void sample(Hunter h,Skin.Motion m,float partial,float dt){
        if(h.action()!=Hunter.DEVOUR){
            weight=Mth.approach(weight,0,dt*.087f);
            return;
        }
        float t=h.mealAge()+partial;
        weight=Stride.ease(t/17)*Stride.ease((LastMeal.END-t)/16);
        Vec3 spot=h.morsel();
        var here=m.rotation.transformInverse(m.look.set((float)spot.x,(float)spot.y,(float)spot.z));
        float blend=Skin.damp(dt,.35f);
        reach=Mth.lerp(blend,reach,Mth.clamp(here.z,.82f,1.46f));
        height=Mth.lerp(blend,height,Mth.clamp(here.y,.10f,.56f));
        lateral=Mth.lerp(blend,lateral,Mth.clamp(here.x,-.25f,.25f));
        // Load, bite, then twist away. A longer pull on the second bite
        // gives the detached arm time to rise before the teeth close again.
        boolean second=t>=40&&t<72;
        float a=t-(t<40?LastMeal.FIRST:second?LastMeal.TEAR:LastMeal.LAST);
        side=(second?-1:1)*Mth.clamp((a+14)/4,0,1);
        press=Stride.ease((a+9)/8)*Stride.ease((5-a)/5);
        pull=Stride.ease(a/6)*Stride.ease((16-a)/7)*(second?1:.66f);
        crush=Stride.ease((a-6)/3)*Stride.ease((13-a)/3);
        open=.059f+.58f*Stride.ease((a+12)/6)*Stride.ease(-a/3)+.29f*crush;
    }
    Vec3 pelvis(){
        return new Vec3(-.09*side*pull,1.15-.21*press+.21*pull,-.54+.145*press-.10*pull);
    }
    Vec3 ribs(){
        return new Vec3(lateral*.51+.093*side*pull,1.47+height*.57-.55*press+.38*pull,reach-1.01+.257*press-.149*pull);
    }
    Vec3 skull(){
        // Draw the chest and head away together between bites, leaving
        // room to see the face from a head resting against the ground.
        return new Vec3(lateral+side*(.033*press+.155*pull),height+1.53-.798*press+.35*pull-.059*crush,
            reach-.70+.332*press-.113*pull);
    }
    Vec3 hand(int sign){
        float brace=sign==1?1:0;
        return new Vec3(lateral+sign*(.56+.135*brace),.167+height*(.8-.61*brace)+.034*pull,
            reach-.03-.33*brace-.11*pull*(1-brace));
    }
}

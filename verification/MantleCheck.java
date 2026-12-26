package io.github.lexlavelock.vorax;

public final class MantleCheck {
    private static void require(boolean ok,String what){
        if(!ok)throw new AssertionError(what);
    }
    public static void main(String[] args){
        require(Mantle.FIRST+3<Mantle.SECOND,"The reaches collapsed onto one beat");
        require(Mantle.rise(Mantle.FIRST)==0,"Unsupported rise");
        require(Mantle.DRIVE-Mantle.SECOND>=4&&Mantle.load(Mantle.DRIVE)==1,"Second shoulder did not load");
        require(Mantle.rise(Mantle.DRIVE)==Mantle.rise(Mantle.SECOND),"Floated during brace");
        require(Mantle.FINISH-Mantle.HEEL>=12&&Mantle.FINISH>Mantle.RELEASE+4,"Chase interrupted recovery");
        require(Mantle.palm(Mantle.HEEL,false)==1&&Mantle.palm(Mantle.RELEASE,false)==1,"Trailing palm left early");
        require(Mantle.palm(Mantle.FINISH,false)==0&&Mantle.step(Mantle.HEEL,false)==1,"Incomplete push off");
        require(Mantle.rise(Mantle.SECOND)>.24&&Mantle.rise(Mantle.SECOND)<.43,"First pull has no weight");
        require(Mantle.rise(Mantle.CLEAR)==1&&Mantle.across(Mantle.ACROSS)==1,"Incomplete landing");
        for(int n=1;n<=Mantle.FINISH*16;n++){
            float t=n/16f,prev=t-1/16f;
            float y=Mantle.rise(t),x=Mantle.across(t);
            require(y>=Mantle.rise(prev)&&x>=Mantle.across(prev),"Reversal");
            require(x==0||y==1,"Cut the lip");
            require(y==0||t>Mantle.KNEE||Mantle.palm(t,true)==1,"Lead slipped during lift");
            require(t<=Mantle.SECOND||t>Mantle.ACROSS||Mantle.palm(t,false)==1,"Second grip slipped");
            require(t<Mantle.KNEE||Mantle.step(t,true)==1,"Third support arrived late");
            require(t<=Mantle.SECOND||t>=Mantle.CLEAR||Mantle.step(t,false)==0,"Lost trailing toe");
            if(n%16==0)require(Math.hypot(y-Mantle.rise(t-1),x-Mantle.across(t-1))<.33,"One-tick jump");
        }
        for(int mask=0;mask<4;mask++)for(int lead:new int[]{-1,1}){
            double width=0;
            for(int hand:new int[]{-1,1}){
                boolean wide=(mask&(hand<0?1:2))!=0;
                double offset=Mantle.width(hand==lead,wide);
                double depth=Mantle.reach(hand==lead,wide);
                width+=offset;
                if(hand!=lead){
                    double toe=Mantle.toeLane(true,wide);
                    require(offset-toe>.30,"First foot overlaps the supporting hand");
                    require(toe+Mantle.toeLane(false,false)>.265,"Feet cross on recovery");
                }
                require(Math.abs(offset-(wide?1:0))+.167<.5,"Palm misses its support");
                require(depth>.167&&depth+.417<1,"Fingers cross an edge");
            }
            if(mask==3)require(width-.334>1.2,"Insufficient room for the head between the arms");
        }
        for(int side=0;side<2;side++){
            double height=-61;
            int fast=0,slow=0;
            while(height<318){
                float p=Mantle.wallPhase(height,side);
                double drive=Mantle.drive(p);
                require(p>=0&&p<1&&drive>.6&&drive<1.35,"Out-of-range wall step");
                require(Math.abs(Mantle.drive(Mantle.wallPhase(height+Mantle.STRIDE*.5,side))-drive)<.00001,"Mismatched arms");
                double next=height+.24*drive;
                double d=Mantle.wallPhase(next,side)-p;
                require(Math.abs(d-Math.round(d)-(next-height)/Mantle.STRIDE)<.00001,"Stride detached from travel");
                if(drive>1.17)fast++;
                if(drive<.81)slow++;
                height=next;
            }
            require(fast>150&&slow>150,"Missing catch or drive");
        }
        System.out.println("Checked alternating wall strokes, independent hand loads, toe support and ordered lip clearance.");
    }
}

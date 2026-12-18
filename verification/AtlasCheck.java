import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.zip.*;
class AtlasCheck {
 static BufferedImage tex;
 static void row(String name,int gum,int v,int root,int y,int length,boolean reverse,int tip){
    int count=0,longTeeth=0;
    for(int i=0;i<length;i++){
        int c=tex.getRGB(root+i,y);
        int edge=tex.getRGB(gum+(reverse?length-1-i:i),v);
        boolean enamel=edge==0xffaca294||edge==0xffc8bfab||edge==0xffe7d5ae;
        if(c!=0&&(!enamel||c!=edge)||tip>=0&&enamel&&c==0)throw new AssertionError(name+" misaligned at "+i);
        if(tip!=0&&tex.getRGB(root+i,y+tip)!=0&&!enamel)throw new AssertionError(name+" loose tip");
        if(tip<0&&tex.getRGB(root+i,y+tip)!=0)throw new AssertionError(name+" exceeds two pixels including lip at "+i);
        if(enamel)count++;
        if(c!=0)longTeeth++;
    }
    if(tip<0&&(longTeeth==0||longTeeth>=count))throw new AssertionError(name+" uniform tooth lengths");
    System.out.println(name+" "+count+" roots aligned to "+length+" gum pixels"+(tip<0?", one pixel: "+(count-longTeeth)+", two: "+longTeeth:""));
 }
 static void solid(String label,int u,int v,int w,int h){
    int ink=0,red=0; Set<Integer> tones=new HashSet<>();
    for(int j=v;j<v+h;j++)for(int i=u;i<u+w;i++){
        int c=tex.getRGB(i,j);
        if((c>>>24)!=255)throw new AssertionError(label+" hole "+i+" "+j);
        if((c>>16&255)>(c>>8&255)*1.5)red++;
        ink++;tones.add(c);
    }
    System.out.println(label+" "+ink+" opaque, "+tones.size()+" shades, "+red+" gum/lining");
    if(red<3||tones.size()<3)throw new AssertionError(label);
 }
 public static void main(String[] args)throws Exception{
    try(var jar=new ZipFile(args[0])){
        tex=ImageIO.read(jar.getInputStream(jar.getEntry("assets/vorax/textures/entity/hide.png")));
    }
    solid("skull underside",8,0,8,8);solid("muzzle underside",6,56,5,6);
    solid("jaw inside",16,17,5,11);solid("throat walls",22,50,12,4);
    solid("throat caps",24,48,8,2);
    if(tex.getWidth()!=128||tex.getHeight()!=64)throw new AssertionError("atlas dimensions");
    // Face UVs increase from chin to crown. The two narrow sockets sit
    // on row 11. The eye quads follow the target independently of the skin.
    for(int y=8;y<14;y++)for(int x=0;x<8;x++){
        boolean socket=y==11&&(x==1||x==2||x==5||x==6);
        int c=tex.getRGB(24+x,y);
        if((c>>>24)!=255||((c&0xffffff)==0x080608)!=socket)
            throw new AssertionError("socket at "+x+","+y);
        if((tex.getRGB(8+x,y)&0xffffff)==0x080608)
            throw new AssertionError("socket on rear of head");
    }
    if(tex.getRGB(37,49)!=0xffffffff)throw new AssertionError("eye sample");
    row("upper front",17,62,64,41,5,false,-1);
    row("upper left",0,62,70,41,6,false,-1);
    row("upper right",11,62,70,41,6,true,-1);
    row("lower front",27,29,77,40,5,false,0);
    row("lower left",0,29,83,40,11,false,1);
    row("lower right",16,29,83,40,11,true,1);
    System.out.println("Two 2x1 sockets, clear rear skull and opaque white gaze sample");
    // The rotated fingers and the toes map the top edge to opposite UV
    // rows. Root and tip checks are independent of the renderer test.
    for(int c=0;c<4;c++){
        int bed=tex.getRGB(3+c,48);
        if(c<3&&(bed!=tex.getRGB(57+c,55)||bed==tex.getRGB(57+c,53)))throw new AssertionError("toe root "+c);
        if(bed!=0xff75665e||bed==tex.getRGB(3+c,50)||bed!=tex.getRGB(56,42)||
           bed!=tex.getRGB(57,41))throw new AssertionError("claw root "+c);
        for(int r=0;r<4;r++){
            boolean hole=c>0&&c<3&&r>0&&r<3;
            if(hole&&tex.getRGB(30+c,50+r)!=0xff080608)
                throw new AssertionError("throat "+c+" "+r);
        }
    }
    if(tex.getRGB(56,41)!=0xffaca294||tex.getRGB(56,40)!=0xffc8bfab||
            tex.getRGB(57,40)!=tex.getRGB(56,40))throw new AssertionError("straight claw tips");
    if(tex.getRGB(98,40)!=0xffc8bfab)throw new AssertionError("inner tooth");
    System.out.println("Top-edge fingertip and toe roots, single-plane ivory nails and clear throat");
 }
}

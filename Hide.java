import java.awt.image.BufferedImage;
import java.util.Random;
import java.io.File;
import javax.imageio.ImageIO;

/** Original low resolution skin atlas. SOUTH faces are mapped bottom to top in model coordinates. */
class Hide {
 static BufferedImage atlas = new BufferedImage(128,64,BufferedImage.TYPE_INT_ARGB);
 static final String keys="0123456789abcdex";
 static final int[] palette={0x080608,0x181417,0x2b2324,0x423838,0x584d4a,0x75665e,0x8a7f74,0xaca294,0xc8bfab,0xe7d5ae,0x2b1113,0x552022,0x863938,0xb54c40,0xf3ead3,0xffffff};
 static Random rand=new Random(151);
 static void pixel(int x,int y,char c){atlas.setRGB(x,y,c=='.'?0:0xff000000|palette[keys.indexOf(c)]);}
 static void wash(int x,int y,int w,int h,String ramp){
    for(int i=0;i<w;i++)for(int j=0;j<h;j++)pixel(x+i,y+j,ramp.charAt(rand.nextInt(ramp.length())));
 }
 static void art(int x,int y,String... lines){
    for(int j=0;j<lines.length;j++)for(int i=0;i<lines[j].length();i++)pixel(x+i,y+lines.length-1-j,lines[j].charAt(i));
 }
 // Small connected patches of the chest palette, with each band wrapping the joint.
 static void flesh(int x,int y,int n,String... rows){
    for(int j=0;j<rows.length;j++){
       String row=rows[j];
       for(int i=0;i<n*4;i++){
          int offset=i/n%2==0?i%n:n-1-i%n;
          char tone=row.charAt(offset);
          if(i/n==1&&tone>'3'&&tone<='7')tone--;
          if((i==0||i==n*3-1)&&tone>'3'&&tone<='7')tone--;
          pixel(x+i,y+rows.length-j-1,tone);
       }
    }
 }
 public static void main(String[] args)throws Exception {
    wash(0,0,64,64,"344455556");
    wash(0,0,32,14,"566677778");
    // The two temple strips meet the forward face at u=0 and u=23.
    // Keep the dark sockets exactly one pixel deep around each front corner.
    art(24,8,"77688877","65466456","20055002","33455433","54a65a45","b45654ab");
    art(8,8,"66778876","67677767","66677666","56666565","55556555","44555445");
    art(0,8,"76777877","45677766","35566766","44567565","55555455","baa65444");
    art(16,8,"77886766","67775654","66676553","56576544","55455555","44556aab");
    wash(0,17,24,9,"2234445a");
    art(18,23,"a8797a","b3253b","345544");
    art(0,23,"aaba87","3ab4b3","344533");art(12,23,"789baa","3b43a3","335443");
    wash(44,17,20,10,"23344455");
    wash(38,0,26,17,"23344445");
    art(55,5,"666545666","457656754","565434565","444353443","676545675","423a44334","567545654","4433b3344","456544554","4343a3434","345534543","333323333");
    art(42,5,"544565445","454474544","443464344","433363334","434373443","433363334","334363433","433353334","333353333","233343332","333343323","223343232");
    wash(0,31,16,14,"3444444555");wash(16,31,12,16,"2333344455");
    wash(28,31,12,16,"2223333444");wash(40,31,16,15,"3334444455");
    for(int x:new int[]{19,25,31,37})art(x,34,"344","345","435","335","324","434","434","323","323","1b2","2a3","212","222");
    wash(0,48,14,8,"2222333ab");
    wash(22,48,12,10,"00000000a");
    wash(36,48,6,5,"xxx");wash(44,48,16,11,"222233334");wash(56,32,8,8,"aababcc");
    wash(0,31,16,4,"344455");wash(16,31,12,3,"234445");wash(28,31,12,3,"234445");wash(40,31,16,4,"345555");
    flesh(0,35,4,"3443","4554","5655","5665","4455","3544","4543","5664","4554","3343");
    flesh(16,34,3,"453","565","453","354","445","454","554","344","343","453","343","323","232");
    flesh(40,35,4,"4554","5676","5565","3445","4554","5654","5543","3454","4454","3544","3433");
    flesh(28,34,3,"344","455","565","455","354","454","543","344","334","323","2a3","3a2","222");
    art(58,21,"544355","534335","423324","434424","443344","543345");
    // Four rows from wrist to fingers. Keep the original seeded wash
    // above so the rest of the atlas does not change when the hand does.
    for(int x:new int[]{3,10})art(x,51,"3223","2aa2","3132","4a34");
    for(int x:new int[]{0,7})art(x,51,"233","323","2a2","b12");
    art(52,48,"333","343","432","3a3","424");
    art(44,53,"34332","324a3","21212");art(52,53,"23343","3a432","21212");
    // At the upper rim the turned fingertip uses v=48 and the toe v=55.
    // The single upward-facing sheet maps its first row to the tip.
    art(3,48,"3232","2aa2","5555");
    art(57,53,"555","3a4","212");
    art(56,40,"5","7","8");art(57,40,"5","8");
    wash(64,0,30,14,"33444455");
    art(84,5,"6665456665","4576567545","5654345655","6765456756","423a443344",
        "5675456545","4433b33444","4565445544","3333233333");
    art(69,5,"5445655445","4544774544","4434664344","4333663334","4343773443",
        "4333663334","3343663433","4333553334","2333443332");
    wash(96,0,16,9,"344455");
    wash(64,16,16,17,"344455");wash(80,16,12,17,"234445");
    wash(92,16,16,18,"344455");wash(108,16,12,19,"234445");
    flesh(64,20,4,"3443","4554","5655","5665","4555","4455","3544",
        "4543","5664","4554","4344","3343","4333");
    flesh(80,19,3,"453","565","453","354","445","454","554","344","343","453","343","323","232","222");
    flesh(92,20,4,"4554","5676","5565","3445","4554","4544","5654",
        "5543","3454","4454","3544","3433","3543","3333");
    flesh(108,19,3,"344","455","565","455","354","454","543","344","334","323","433","332","2a3","3a2","222","212");
    // Muzzle, jaw and throat occupy independent islands. Paint after the body
    // so that changing the face never shifts the seeded skin pattern.
    wash(0,56,22,8,"556677");
    art(11,56,"55565","56665","66665","56666","56665","45655");
    // With local Y up, DOWN is the roof of the mouth. From the hinge
    // to the nose, continue the roof across the skull / muzzle seam.
    art(8,0,"44455444","43344334","43aaaa34","3ba00ab3",
            "3ba00ab3","3cbabbc3","a6bccb7a","ababba6b");
    art(6,56,"6acba","bcbab","7bcb6","abcba","6ccc7","b87a8");
    // A worn upper tooth line and a flesh-coloured lower lip. Leave a gap
    // between the incisors, with the gum fading into the cheek at the hinge.
    art(0,62,"555654","8a87ba");art(11,62,"456555","ab78a8");
    art(6,62,"56565","a010a");art(17,62,"45654","798a8");
    wash(0,17,32,13,"233445");
    // Lower inner face. A dark cleft splits two rows of muscle, then
    // gives way to a glint of saliva and a broken rim of enamel.
    art(16,17,"2aaa2","aa0aa","b000b","aa0ab","bbcba","6cbcb",
            "bcbcb","6ccdb","abcca","baab6","47b74");
    art(11,17,"34443","44544","45554","44554","45554","45454","45554","45654","55555","45554","45554");
    art(0,28,"54ba7aa8a47","56655554434");art(16,28,"74a8aa7ab45","43445555665");
    art(11,28,"43334","34443");art(27,28,"4a7b4","56665");
    wash(22,48,14,5,"0000000a");
    // Hinge at half the jaw angle. Cover both caps and all four sides,
    // including the throat visible from below during a leap.
    art(24,48,"baab","2aa2");art(28,48,"baab","abbb");
    art(22,50,"ab","ba","aa","ac");art(24,50,"4334","3aa3","2aa2","3ab3");
    art(28,50,"ba","ab","aa","ca");art(30,50,"bbab","a00a","b00a","abcb");
    // Single native texel for the four straight throat teeth.
    art(98,40,"8");
    // Continue the inner eye corners around the sloping bridge. The top
    // strip runs from the skull to the lip. The sides have opposite UVs.
    wash(22,55,20,9,"556667");
    art(32,55,"353","454","565","565","676","667","565");
    art(22,62,"5665443","5454344");art(32,62,"3445665","4434545");
    // A few short hanging locks, darker at the roots. Dots are cut out.
    art(49,59,"44544","56565","46.54",".5.4.");
    art(58,59,"444","565","456",".5.");
    // One texel per gum pixel. Upper rows grow down, lower rows grow up.
    // The open side columns at 1 and 4 leave room for lower teeth at
    // columns 7 and 10, since the lower jaw starts six pixels farther back.
    // A broken incisor or a worn molar ends at the lip. Only intact teeth extend.
    art(64,40,".9..8",".....");
    art(70,40,"8.8...","......");
    art(77,40,"..7..");
    art(83,40,".......9...","....7..8..7");
    var file=new File("src/main/resources/assets/vorax/textures/entity/hide.png");
    file.getParentFile().mkdirs(); ImageIO.write(atlas,"png",file);
 }
}

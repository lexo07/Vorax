package io.github.lexlavelock.checks;

import io.github.lexlavelock.vorax.Surface;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Only ever invoked in the disposable world of the client checks. */
final class RouteChecks {
 static final int X=-16, Y=12, Z=-14;
 static final String[] cases={
     "hall","diagonal","switchback","brokenRock","catacomb","banks",
     "knee","ramp","squeeze","curved","alcove","sinkhole",
     "dripstone","cliff","overhang","seal","stairbend","chicane",
     "chasm","fork","corner","floorRace","dogleg","longexit",
     "vault","spires","rim","waterpit","split","thin",
     "pillars","trench","tower","under",
     "doorL","doorR","northL","northR","closedDoor",
     "slabPass","slabTurn","pathPass","carpetPass","mixedPass",
 };
 static BlockPos at(int x,int y,int z){return new BlockPos(X+x,Y+y,Z+z);}
 static net.minecraft.world.level.block.state.BlockState state(char s){
    return switch(s){
     case '#'->Blocks.BEDROCK.defaultBlockState();
     case '.'->Blocks.AIR.defaultBlockState();
     case 'w'->Blocks.WATER.defaultBlockState();
     case 's'->Blocks.STONE_SLAB.defaultBlockState();
     case 'a'->Blocks.STONE_STAIRS.defaultBlockState().setValue(net.minecraft.world.level.block.StairBlock.FACING,Direction.EAST);
     case 'p'->Blocks.DIRT_PATH.defaultBlockState();
     case 'c'->Blocks.RED_CARPET.defaultBlockState();
     case 'f'->Blocks.OAK_FENCE.defaultBlockState();
     case 'd'->Blocks.POINTED_DRIPSTONE.defaultBlockState().setValue(net.minecraft.world.level.block.PointedDripstoneBlock.TIP_DIRECTION,Direction.DOWN);
     case 'u'->Blocks.POINTED_DRIPSTONE.defaultBlockState().setValue(net.minecraft.world.level.block.PointedDripstoneBlock.TIP_DIRECTION,Direction.UP);
     case 'n'->Blocks.SNOW.defaultBlockState();
     case 't'->Blocks.STONE.defaultBlockState();
     default->throw new IllegalArgumentException("Unknown tile "+s);
    };
 }
 static BlockPos startCell,endCell;
 static final int WIDTH=36,DEPTH=27;
 static char[][][] board;
 static void fill(int a,int b,int i,int j,int k,int m,char c){
    for(int x=a;x<=b;x++)for(int z=i;z<=j;z++)for(int y=k;y<=m;y++)board[x][z][y+1]=c;
 }
 static void wall(int a,int b,int i,int j){fill(a,b,i,j,0,5,'#');}
 static void open(int a,int b,int i,int j){fill(a,b,i,j,0,4,'.');}
 static void line(int a,int b,int i,int j,int height){fill(a,b,i,j,0,height-1,'.');}
 static void course(ServerLevel l,String key) {
    board=new char[WIDTH][DEPTH][7];
    fill(0,WIDTH-1,0,DEPTH-1,-1,5,'#');
    open(1,34,1,25);
    startCell=at(2,0,13);endCell=at(33,0,13);
    switch(key){
     // Only a ceiling traversal can cross the middle of this room.
     case "vault"->{
        wall(1,34,1,25);open(1,34,6,20);
        fill(9,25,6,20,0,1,'w');
        fill(7,8,6,20,0,2,'#');fill(26,27,6,20,0,2,'#');
        startCell=at(7,3,13);endCell=at(27,3,13);
        fill(5,6,6,20,0,4,'#');fill(28,29,6,20,0,4,'#');
     }
     case "spires"->{
        wall(1,34,1,25);line(1,34,13,13,5);
        fill(6,30,13,13,-1,-1,'w');
        fill(6,30,13,13,3,4,'#');
        fill(6,30,13,13,2,2,'d');
     }
     case "rim"->{
        wall(1,34,1,25);line(1,34,12,14,5);
        fill(5,13,12,14,0,3,'#');fill(21,26,12,14,0,2,'#');
        fill(28,31,12,14,0,1,'#');
     }
     case "waterpit"->{
        fill(8,25,1,25,0,0,'w');
        fill(4,7,1,25,0,2,'#');fill(26,27,1,25,0,2,'#');
        fill(2,3,1,25,0,4,'#');fill(28,30,1,25,0,4,'#');
        startCell=at(6,3,13);endCell=at(27,3,13);
     }
     case "split"->{
        wall(15,19,1,25);
        line(15,19,10,10,1);line(15,19,19,19,4);
        for(int x=12;x<23;x++){fill(x,x,9,9,0,0,'u');fill(x,x,11,11,1,1,'d');}
     }
     case "thin"->{
        wall(1,34,1,25);line(1,34,13,13,4);
        fill(6,8,13,13,0,0,'s');fill(9,13,13,13,0,0,'#');
        fill(10,12,13,13,2,4,'#');fill(14,16,13,13,0,0,'s');
        fill(18,24,13,13,1,4,'#');fill(27,29,13,13,0,0,'p');
     }
     case "pillars"->{
        for(int x=5;x<31;x+=3)for(int z=3;z<24;z+=3){
            wall(x,x,z,z);if(x%2==0)fill(x,x,z+1,z+1,0,0,'s');
            if(z%2==0)fill(x-1,x-1,z,z,3,3,'d');
        }
     }
     case "trench"->{
        fill(6,28,1,25,0,0,'t');
        fill(6,28,11,15,0,0,'.');
        fill(11,23,12,14,-1,-1,'w');
        fill(8,27,1,10,0,4,'#');fill(7,27,16,25,0,4,'#');
     }
     case "tower"->{
        fill(20,34,1,25,0,2,'#');endCell=at(33,3,13);
     }
     case "under"->{
        wall(8,28,1,25);line(8,20,13,13,1);line(20,20,13,17,1);line(20,28,17,17,2);
     }
     case "doorL","doorR","closedDoor"->{
        wall(1,34,1,25);line(1,34,13,13,2);
     }
     case "northL","northR"->{
        wall(1,34,1,25);line(16,16,1,25,2);
        startCell=at(16,0,2);endCell=at(16,0,24);
     }
     case "hall"->{}
     case "slabPass","slabTurn","pathPass","carpetPass","mixedPass"->{
       char floor=key.equals("pathPass")?'p':key.equals("carpetPass")?'c':'s';
       fill(1,34,1,25,-1,-1,floor);
       if(key.equals("slabTurn"))wall(13,14,1,15);
       if(key.equals("mixedPass")){
           fill(11,14,1,25,-1,-1,'c');
           fill(15,19,1,25,-1,-1,'p');
           fill(20,23,1,25,-1,-1,'#');
       }
     }
     case "diagonal"->{startCell=at(2,0,2);endCell=at(33,0,24);}
     case "switchback"->{
       wall(1,34,1,25);
       line(1,9,13,13,3);line(9,9,13,18,2);
       line(9,16,18,18,3);line(16,16,8,18,2);
       line(16,26,8,8,1);line(26,26,8,13,2);line(26,34,13,13,3);
     }
     case "brokenRock"->{
       wall(1,34,1,25);line(1,34,13,13,4);
       char[] tops="scsp.ansp.asct..pscc...sa.pt..".toCharArray();
       for(int i=0;i<tops.length&&i+3<33;i++)fill(i+3,i+3,13,13,0,0,tops[i]);
     }
     case "catacomb"->{
       fill(1,34,1,25,2,5,'#');
       for(int x=4;x<=32;x+=4){int z=x%8==0?10:16;wall(x,x,1,z-1);wall(x,x,z+1,25);}
     }
     case "banks"->{fill(8,27,8,19,-1,-1,'w');}
     case "knee"->{
       wall(1,34,1,25);line(1,34,13,13,2);
       for(int x=7;x<=26;x+=4){fill(x,x+1,13,13,0,0,'s');}
     }
     case "ramp"->{
       wall(1,34,1,25);line(1,34,13,13,4);
       for(int x=4;x<=26;x+=5){
         fill(x,x,13,13,0,0,'s');fill(x+1,x+1,13,13,0,0,'a');
         fill(x+2,x+2,13,13,0,1,'t');fill(x+3,x+3,13,13,0,0,'t');
       }
     }
     case "squeeze"->{wall(1,34,1,25);line(1,34,13,13,4);fill(8,16,13,13,2,4,'#');fill(18,26,13,13,1,4,'#');}
     case "curved"->{
       wall(1,34,1,25);int old=13;
       for(int x=1;x<35;x++){
         int z=13+(int)Math.round(6*Math.sin((x-2)*Math.PI/15.5));
         line(x,x,Math.min(old,z)-1,Math.max(old,z)+1,2+(x/6)%2);
         if(x%6==3&&x>3&&x<33)fill(x,x,z-1,z,0,0,'s');
         old=z;
       }
     }
     case "alcove"->{
       startCell=at(16,0,13);wall(5,17,10,10);wall(5,17,16,16);wall(17,17,10,16);
     }
     case "sinkhole"->{
       fill(10,24,6,20,-1,-1,'w');
       for(int j=7;j<=19;j+=3){fill(13,14,j,j,-1,0,'t');}
     }
     case "dripstone"->{
       fill(1,34,1,25,3,5,'#');
       for(int x=4;x<32;x+=3)for(int z=3;z<=23;z+=2){
        int edge=z+((x+z)%4==0?1:0);
        if((x+z)%3==1){fill(x,x,edge,edge,0,0,'u');}
        else{fill(x,x,edge,edge,2,2,'#');fill(x,x,edge,edge,1,1,'d');}
       }
     }
     case "cliff"->{fill(11,34,1,25,0,2,'#'); endCell=at(33,3,13);}
     case "overhang"->{wall(10,24,1,25);line(10,24,9,9,1);fill(1,34,1,25,3,5,'#');}
     case "seal"->{wall(16,16,1,25);}
     case "stairbend"->{
       wall(1,34,1,25);line(1,12,13,13,3);line(12,12,13,18,4);
       line(12,22,18,18,4);line(22,22,13,18,3);line(22,34,13,13,3);
       fill(12,12,13,14,0,0,'s');fill(12,12,15,17,0,0,'t');
       fill(12,21,18,18,0,0,'t');fill(22,22,18,18,0,0,'a');
       fill(22,22,14,17,0,0,'s');
     }
     case "chicane"->{
       for(int i=6;i<32;i+=6){boolean near=i%12==0;wall(i,i+1,near?1:11,near?15:25);}
     }
     case "chasm"->{
       // Travel through a wall-backed fissure over a dry void.
       wall(1,34,1,25);line(1,34,13,13,3);fill(9,24,13,13,-1,-1,'.');
     }
     case "fork"->{
       wall(1,34,1,25);line(1,34,13,13,4);
       line(10,10,10,13,3);line(10,22,10,10,3);line(22,22,10,13,3);
       fill(11,21,13,13,1,4,'#');
     }
     case "corner"->{wall(10,10,1,17);wall(11,28,18,18);fill(1,34,1,25,2,5,'#');}
     case "floorRace"->{fill(1,34,1,25,2,5,'#');for(int i:new int[]{6,15,23,29})wall(i,i,12,14);}
     case "dogleg"->{wall(15,25,1,22);fill(1,34,1,25,2,5,'#');}
     case "longexit"->{
       wall(1,34,1,25);line(1,34,13,13,3);line(9,9,2,13,2);
       line(9,23,2,2,3);line(23,23,2,13,2);wall(15,16,13,13);
     }
     default->throw new IllegalArgumentException(key);
    }
    for(int x=0;x<WIDTH;x++)for(int z=0;z<DEPTH;z++){
       var base=at(x,-2,z);if(!l.getBlockState(base).is(Blocks.BEDROCK))l.setBlock(base,state('#'),2|16|32);
    }
    for(int x=0;x<WIDTH;x++)for(int z=0;z<DEPTH;z++)for(int y=-1;y<=5;y++){
       var pos=at(x,y,z);
       var block=state(board[x][z][y+1]);
       if(l.getBlockState(pos)!=block)l.setBlock(pos,block,2|16|32);
    }
    if(key.startsWith("door")||key.startsWith("north")||key.equals("closedDoor")){
        var panel=Blocks.OAK_DOOR.defaultBlockState()
            .setValue(DoorBlock.FACING,key.startsWith("north")?Direction.NORTH:Direction.EAST)
            .setValue(DoorBlock.OPEN,!key.equals("closedDoor"))
            .setValue(DoorBlock.HINGE,key.endsWith("R")?DoorHingeSide.RIGHT:DoorHingeSide.LEFT);
        l.setBlock(at(16,0,13),panel.setValue(DoorBlock.HALF,DoubleBlockHalf.LOWER),2|16|32);
        l.setBlock(at(16,1,13),panel.setValue(DoorBlock.HALF,DoubleBlockHalf.UPPER),2|16|32);
    }
 }



 static void run(ServerLevel level){
    for(String key:cases){
        course(level,key);
        verify(level,startCell,endCell,key,false);
        verify(level,endCell,startCell,key,true);
    }
 }

 private static double tread(ServerLevel level,BlockPos cell){
    var below=cell.below();
    return below.getY()+level.getBlockState(below).getCollisionShape(level,below).bounds().maxY;
 }

 private static void verify(ServerLevel level,BlockPos a,BlockPos b,String key,boolean reverse){
    var route=new Surface(level).find(a,b,false,256);
    boolean levelPath=key.equals("slabPass")||key.equals("pathPass")||key.equals("carpetPass");
    boolean measure=levelPath||key.equals("slabTurn")||key.equals("mixedPass");
    boolean safe=true,wall=false,roof=false;
    Vec3 prev=Vec3.atBottomCenterOf(a);
    if(measure)prev=prev.add(0,tread(level,a)-a.getY(),0);
    Direction face=Direction.DOWN;
    for(var step:route.steps()){
        if(face.getAxis().isHorizontal()&&step.face()==face.getOpposite())safe=false;
        face=step.face();
        wall|=face.getAxis().isHorizontal();
        roof|=face==Direction.UP;
        var pt=step.feet();
        if(measure&&!step.transfer()&&Math.abs(pt.y-tread(level,step.pos()))>.001)safe=false;
        for(int sample=1;sample<=8;sample++){
            var p=prev.lerp(pt,sample/8.);
            var box=new AABB(p.x-.39,p.y+.0001,p.z-.39,p.x+.39,p.y+.78,p.z+.39);
            if(!level.noBlockCollision(null,box)||level.containsAnyLiquid(box)){
                safe=false;
                break;
            }
        }
        prev=pt;
    }
    boolean contacts=switch(key){
        case "vault","waterpit"->wall&&roof;
        case "cliff","rim","spires","tower"->wall;
        case "seal","closedDoor"->true;
        default->!wall&&!roof;
    };
    boolean reaches=(key.equals("seal")||key.equals("closedDoor"))?!route.reached():
        route.reached()&&!route.steps().isEmpty()&&route.steps().getLast().pos().equals(b);
    Check.check(safe&&contacts&&reaches&&route.expanded()<=(levelPath?1:256),
        key+(reverse?" return":" outward")+" reached="+route.reached()+" clear="+safe+
        " wall="+wall+" roof="+roof+" expansions="+route.expanded());
 }
}

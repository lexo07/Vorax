package io.github.lexlavelock.vorax;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Matrix4f;

final class MeshAccess {
    static void apply(PoseStack stack,Matrix4f transform){stack.mulPose(transform);}
    static void cube(ModelPart.Cube cube,PoseStack.Pose pose,VertexConsumer buffer,int light,int overlay){
        cube.compile(pose,buffer,light,overlay,0xffffffff);
    }
    static void eye(VertexConsumer buffer,PoseStack.Pose pose,float x,float y,float z,float u,float v){
        buffer.addVertex(pose,x,y,z).setColor(0xffffffff).setUv(u,v)
            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0,1,0);
    }
}

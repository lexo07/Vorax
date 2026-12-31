package io.github.lexlavelock.vorax;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Matrix4f;

final class MeshAccess {
    static void apply(PoseStack stack,Matrix4f transform){
        // mulPoseMatrix in 1.20 does not update the normal matrix.
        stack.mulPoseMatrix(transform);
        stack.last().normal().mul(transform.normal(NORMAL));
    }
    private static final org.joml.Matrix3f NORMAL=new org.joml.Matrix3f();
    static void cube(ModelPart.Cube cube,PoseStack.Pose pose,VertexConsumer buffer,int light,int overlay){
        cube.compile(pose,buffer,light,overlay,1,1,1,1);
    }
    static void eye(VertexConsumer buffer,PoseStack.Pose pose,float x,float y,float z,float u,float v){
        buffer.vertex(pose.pose(),x,y,z).color(255,255,255,255).uv(u,v)
            .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT).normal(0,1,0).endVertex();
    }
}

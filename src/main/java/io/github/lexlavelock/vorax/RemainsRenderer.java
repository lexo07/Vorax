package io.github.lexlavelock.vorax;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.model.geom.*;
import net.minecraft.client.model.geom.builders.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

/** Use the active resource pack. A second observer may first see this long after the fall. */
final class RemainsRenderer extends EntityRenderer<Remains> {
    private static final ResourceLocation SKIN=ResourceLocation.withDefaultNamespace("textures/entity/zombie/zombie.png"),
        COLLAR=ResourceLocation.withDefaultNamespace("textures/block/nether_wart_block.png");
    private final ModelPart body,collar;
    RemainsRenderer(EntityRendererProvider.Context context){
        super(context);
        body=context.bakeLayer(ModelLayers.ZOMBIE);
        body.getChild("head").visible=body.getChild("hat").visible=false;
        MeshDefinition mesh=new MeshDefinition();
        mesh.getRoot().addOrReplaceChild("collar",CubeListBuilder.create().texOffs(0,0)
            .addBox(-2,-1,-2,4,1,4),PartPose.ZERO);
        collar=LayerDefinition.create(mesh,16,16).bakeRoot();
    }
    public ResourceLocation getTextureLocation(Remains e){return SKIN;}
    public void render(Remains e,float yaw,float partial,PoseStack pose,MultiBufferSource buffers,int light){
        float drop=Math.min(1,(e.age()+partial)/6f);
        float fall=Stride.ease((e.age()+partial)/11f);
        float a=fall*1.5707963f;
        int sign=(e.getId()&1)==0?-1:1;
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-e.getYRot()));
        pose.translate(0,.75*Math.cos(a)+.137*Math.sin(a)+e.rise()*(1-drop*drop),-.48*(1-fall));
        pose.mulPose(Axis.XP.rotation((float)Math.PI-a));
        pose.translate(0,-.75,0);
        body.getChild("right_arm").zRot=fall*(.23f+.11f*sign);
        body.getChild("left_arm").zRot=fall*(-.23f+.11f*sign);
        body.getChild("right_arm").xRot=-(1-fall)*.91f;
        body.getChild("left_arm").xRot=-(1-fall)*1.19f;
        body.getChild("left_leg").zRot=-.09f*fall;
        body.getChild("right_leg").zRot=.145f*fall;
        body.render(pose,buffers.getBuffer(RenderType.entityCutoutNoCull(SKIN)),light,OverlayTexture.NO_OVERLAY);
        collar.render(pose,buffers.getBuffer(RenderType.entityCutoutNoCull(COLLAR)),light,OverlayTexture.NO_OVERLAY);
        pose.popPose();
    }
}

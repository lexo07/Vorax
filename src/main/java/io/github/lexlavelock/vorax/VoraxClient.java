package io.github.lexlavelock.vorax;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@Mod(value=Vorax.ID,dist=Dist.CLIENT)
public final class VoraxClient {
    public VoraxClient(IEventBus bus,ModContainer container){
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
        bus.addListener(VoraxClient::register);
        Hunter.debris=Tremor::hit;
        Hunter.headEaten=DeathView::headEaten;
        bus.addListener((net.neoforged.neoforge.client.event.sound.SoundEngineLoadEvent e)->DeathView.soundReady(e.getEngine()));
        var events=net.neoforged.neoforge.common.NeoForge.EVENT_BUS;
        if(ClientEffects.init()){
            events.addListener((net.neoforged.neoforge.event.tick.PlayerTickEvent.Post e)->ClientEffects.recover(e.getEntity()));
            events.addListener(ClientEffects::renderPlayer);
            events.addListener(net.neoforged.bus.api.EventPriority.LOW,DeathView::turn);
        }
        events.addListener((net.neoforged.neoforge.client.event.ClientTickEvent.Post e)->DeathView.tick());
        events.addListener((net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut e)->DeathView.clear());
        events.addListener((net.neoforged.neoforge.client.event.RenderGuiEvent.Pre e)->{
            if(DeathView.watching())e.setCanceled(true);
        });
        events.addListener((net.neoforged.neoforge.client.event.ScreenEvent.Render.Pre e)->{
            if(DeathView.draw(e.getScreen(),e.getGuiGraphics(),e.getMouseX(),e.getMouseY(),e.getPartialTick()))e.setCanceled(true);
        });
        events.addListener((net.neoforged.neoforge.client.event.RenderGuiEvent.Post e)->{
            if(DeathView.dark()){
                var g=e.getGuiGraphics();
                g.fill(0,0,g.guiWidth(),g.guiHeight(),0xff000000);
            }
        });
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(VoraxClient::camera);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(GripView::fieldOfView);
        Hunter.clientTick=Stride::tick;
    }
    static void camera(net.neoforged.neoforge.client.event.ViewportEvent.ComputeCameraAngles event){
        GripView.camera(event);
        Tremor.apply(event);
    }
    static void register(EntityRenderersEvent.RegisterRenderers event){
        event.registerEntityRenderer(Vorax.TYPE.get(),Skin::new);
        event.registerEntityRenderer(Vorax.REMAINS.get(),RemainsRenderer::new);
    }
}

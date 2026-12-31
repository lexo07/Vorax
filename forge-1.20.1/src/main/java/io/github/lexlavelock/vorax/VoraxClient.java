package io.github.lexlavelock.vorax;

import net.minecraftforge.client.event.*;
import net.minecraftforge.client.event.sound.SoundEngineLoadEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;

final class VoraxClient {
    static void init(IEventBus bus){
        Hunter.debris=Tremor::hit;
        Hunter.clientTick=Stride::tick;
        Hunter.headEaten=DeathView::headEaten;
        bus.addListener(VoraxClient::register);
        bus.addListener((SoundEngineLoadEvent e)->DeathView.soundReady(e.getEngine()));
        var events=MinecraftForge.EVENT_BUS;
        events.addListener(DeathView::filter);
        if(ClientEffects.init()){
            events.addListener((TickEvent.PlayerTickEvent e)->{
                if(e.phase==TickEvent.Phase.END)ClientEffects.recover(e.player);
            });
            events.addListener(ClientEffects::renderPlayer);
            events.addListener(net.minecraftforge.eventbus.api.EventPriority.LOW,DeathView::turn);
        }
        events.addListener((TickEvent.ClientTickEvent e)->{
            if(e.phase==TickEvent.Phase.END)DeathView.tick();
        });
        events.addListener((ClientPlayerNetworkEvent.LoggingOut e)->DeathView.clear());
        events.addListener((RenderGuiEvent.Post e)->{
            if(DeathView.dark()){
                var g=e.getGuiGraphics();
                g.fill(0,0,g.guiWidth(),g.guiHeight(),0xff000000);
            }
        });
        events.addListener(VoraxClient::camera);
        events.addListener(GripView::fieldOfView);
    }
    private static void camera(ViewportEvent.ComputeCameraAngles event){
        GripView.camera(event);
        Tremor.apply(event);
    }
    private static void register(EntityRenderersEvent.RegisterRenderers event){
        event.registerEntityRenderer(Vorax.TYPE.get(),Skin::new);
        event.registerEntityRenderer(Vorax.REMAINS.get(),RemainsRenderer::new);
    }
}

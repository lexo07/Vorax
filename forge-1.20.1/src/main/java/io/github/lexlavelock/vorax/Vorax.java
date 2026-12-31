package io.github.lexlavelock.vorax;

import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.*;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.registries.DeferredRegister;

@Mod(Vorax.ID)
public final class Vorax extends VoraxContent {
    static boolean addon(String id){
        return switch(id){
            case "ragdollified","ragdollifiedamp","ragdollifiedpr"->net.minecraftforge.fml.ModList.get().isLoaded(id);
            default->false;
        };
    }
    static MobEffect stun(){return STUN.get();}
    static final DeferredRegister<Item> ITEMS=DeferredRegister.create(Registries.ITEM,ID);
    static final DeferredRegister<EntityType<?>> ENTITIES=DeferredRegister.create(Registries.ENTITY_TYPE,ID);
    static final DeferredRegister<MobEffect> EFFECTS=DeferredRegister.create(Registries.MOB_EFFECT,ID);
    static final Supplier<MobEffect> STUN=EFFECTS.register("stunned",()->{
        var effect=new MobEffect(MobEffectCategory.HARMFUL,0x521321){};
        for(var key:java.util.List.of(Attributes.MOVEMENT_SPEED,Attributes.ATTACK_SPEED))
            effect.addAttributeModifier(key,"c738cf8d-6b2a-48a3-8355-2bc2e89bf013",-1,AttributeModifier.Operation.MULTIPLY_TOTAL);
        return effect;
    });
    public static final Supplier<EntityType<Hunter>> TYPE=ENTITIES.register(ID,()->
        EntityType.Builder.of(Hunter::new,MobCategory.MONSTER).sized(.90f,2.94f)
        .clientTrackingRange(7).updateInterval(2).build(ID+":"+ID));
    public static final Supplier<ForgeSpawnEggItem> SPAWN_EGG=ITEMS.register("vorax_spawn_egg",()->
        new ForgeSpawnEggItem(TYPE,0x3C2D2A,0xB99771,new Item.Properties()));
    static final Supplier<EntityType<Remains>> REMAINS=ENTITIES.register("remains",()->
        EntityType.Builder.of(Remains::new,MobCategory.MISC).sized(.55f,.31f)
        .noSummon().clientTrackingRange(4).updateInterval(40).build(ID+":remains"));


    public Vorax(FMLJavaModLoadingContext context){
        var bus=context.getModEventBus();
        ENTITIES.register(bus);ITEMS.register(bus);SOUNDS.register(bus);EFFECTS.register(bus);
        bus.addListener(Vorax::creativeItems);
        bus.addListener(Vorax::attributes);
        context.registerConfig(ModConfig.Type.SERVER,SPEC,ID+"-server.toml");
        var game=MinecraftForge.EVENT_BUS;
        game.addListener((TickEvent.LevelTickEvent e)->{
            if(e.phase==TickEvent.Phase.END)Encounter.tick(e.level);
        });
        game.addListener(EventPriority.LOWEST,Encounter::place);
        game.addListener(EventPriority.LOWEST,Encounter::dig);
        game.addListener(EventPriority.LOWEST,Encounter::startDig);
        game.addListener(Encounter::activity);
        game.addListener(Encounter::join);game.addListener(Encounter::leave);
        game.addListener(Encounter::commands);game.addListener(Encounter::stop);
        game.addListener((TickEvent.PlayerTickEvent e)->{
            if(e.phase==TickEvent.Phase.END)Impact.tick(e.player);
        });
        game.addListener(Impact::fall);
        // Forge 1.20.1 has no player jump-strength attribute.
        game.addListener((net.minecraftforge.event.entity.living.LivingEvent.LivingJumpEvent e)->{
            if(e.getEntity() instanceof net.minecraft.world.entity.player.Player p&&p.hasEffect(stun()))
                p.setDeltaMovement(p.getDeltaMovement().multiply(1,0,1));
        });
        game.addListener(Impact::exit);game.addListener(Impact::death);
        game.addListener(Impact::attack);game.addListener(Impact::use);
        if(FMLEnvironment.dist==Dist.CLIENT)VoraxClient.init(bus);
    }
    static void creativeItems(BuildCreativeModeTabContentsEvent event){
        if(event.getTabKey()==CreativeModeTabs.SPAWN_EGGS)event.accept(SPAWN_EGG.get());
    }
    static void attributes(EntityAttributeCreationEvent event){
        event.put(TYPE.get(),Monster.createMonsterAttributes()
            .add(Attributes.MAX_HEALTH,450).add(Attributes.ATTACK_DAMAGE,DAMAGE)
            .add(Attributes.FOLLOW_RANGE,60).add(Attributes.MOVEMENT_SPEED,.34)
            .add(Attributes.KNOCKBACK_RESISTANCE,.85).build());
    }
}

package io.github.lexlavelock.vorax;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.*;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.*;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.*;
import java.util.function.Supplier;

@Mod(Vorax.ID)
public final class Vorax extends VoraxContent {
    static boolean addon(String id){return net.neoforged.fml.ModList.get().isLoaded(id);}
    static net.minecraft.core.Holder<MobEffect> stun(){return STUN;}
    static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(ID);
    static final DeferredRegister<EntityType<?>> ENTITIES=DeferredRegister.create(Registries.ENTITY_TYPE,ID);
    static final DeferredRegister<MobEffect> EFFECTS=DeferredRegister.create(Registries.MOB_EFFECT,ID);
    static final DeferredHolder<MobEffect,MobEffect> STUN=EFFECTS.register("stunned",()->{
        ResourceLocation id=ResourceLocation.fromNamespaceAndPath(ID,"stunned");
        MobEffect effect=new MobEffect(MobEffectCategory.HARMFUL,0x521321){};
        for(var key:java.util.List.of(Attributes.MOVEMENT_SPEED,Attributes.JUMP_STRENGTH,Attributes.ATTACK_SPEED))
            effect.addAttributeModifier(key,id,-1,AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        return effect;
    });
    public static final Supplier<EntityType<Hunter>> TYPE=ENTITIES.register(ID,()->
        EntityType.Builder.of(Hunter::new,MobCategory.MONSTER).sized(.90f,2.94f).eyeHeight(2.44f)
        .clientTrackingRange(7).updateInterval(2).build(ID+":"+ID));
    public static final Supplier<DeferredSpawnEggItem> SPAWN_EGG=ITEMS.register("vorax_spawn_egg",()->
        new DeferredSpawnEggItem(TYPE,0x3C2D2A,0xB99771,new Item.Properties()));
    static final Supplier<EntityType<Remains>> REMAINS=ENTITIES.register("remains",()->
        EntityType.Builder.of(Remains::new,MobCategory.MISC).sized(.55f,.31f)
        .noSummon().clientTrackingRange(4).updateInterval(40).build(ID+":remains"));
    public Vorax(IEventBus bus,ModContainer container){
        ENTITIES.register(bus); ITEMS.register(bus); SOUNDS.register(bus); EFFECTS.register(bus);
        bus.addListener(Vorax::creativeItems);
        bus.addListener(Vorax::attributes);
        container.registerConfig(ModConfig.Type.SERVER,SPEC,ID+"-server.toml");
        var game=NeoForge.EVENT_BUS;
        game.addListener((net.neoforged.neoforge.event.tick.LevelTickEvent.Post e)->Encounter.tick(e.getLevel()));
        game.addListener(net.neoforged.bus.api.EventPriority.LOWEST,Encounter::place);
        game.addListener(net.neoforged.bus.api.EventPriority.LOWEST,Encounter::dig);
        game.addListener(net.neoforged.bus.api.EventPriority.LOWEST,Encounter::startDig);
        game.addListener(Encounter::activity);
        game.addListener(Encounter::join);game.addListener(Encounter::leave);
        game.addListener(Encounter::commands);game.addListener(Encounter::stop);
        game.addListener((net.neoforged.neoforge.event.tick.PlayerTickEvent.Post e)->Impact.tick(e.getEntity()));game.addListener(Impact::fall);
        game.addListener(Impact::exit);game.addListener(Impact::death);
        game.addListener(Impact::attack);game.addListener(Impact::use);
    }
    static void creativeItems(BuildCreativeModeTabContentsEvent event){
        if(event.getTabKey()==CreativeModeTabs.SPAWN_EGGS)event.accept(SPAWN_EGG.get());
    }
    static void attributes(EntityAttributeCreationEvent event){
        event.put(TYPE.get(),Monster.createMonsterAttributes()
            .add(Attributes.MAX_HEALTH,450).add(Attributes.ATTACK_DAMAGE,DAMAGE)
            .add(Attributes.FOLLOW_RANGE,60).add(Attributes.MOVEMENT_SPEED,.34)
            .add(Attributes.KNOCKBACK_RESISTANCE,.85).add(Attributes.STEP_HEIGHT,.6).build());
    }
}

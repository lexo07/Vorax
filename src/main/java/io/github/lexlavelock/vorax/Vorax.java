package io.github.lexlavelock.vorax;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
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
public final class Vorax {
    public static final String ID="vorax";
    static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(ID);
    static final DeferredRegister<EntityType<?>> ENTITIES=DeferredRegister.create(Registries.ENTITY_TYPE,ID);
    static final DeferredRegister<SoundEvent> SOUNDS=DeferredRegister.create(Registries.SOUND_EVENT,ID);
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
    private static Supplier<SoundEvent> sound(String name){
        return SOUNDS.register(name,()->SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(ID,name)));
    }
    static final Supplier<SoundEvent> RUMBLE=sound("rumble"),SNARL=sound("snarl"),LURKING=sound("lurking"),
        SCREAM=sound("scream"),GROWLING=sound("growling"),MUTTER=sound("mutter"),WARNING=sound("warning"),NEARBY=sound("nearby");
    static final Supplier<SoundEvent> SCRAPE=sound("scrape"),BREATH=sound("breath"),CRY=sound("cry"),HUNT=sound("hunt"),SNIFF=sound("sniff"),
        RAGE=sound("rage"),CRACK=sound("blow"),POUNCE=sound("pounce"),GRIP=sound("grip"),HURT=sound("hurt"),
        ECHO=sound("echo"),RATTLE=sound("rattle"),SNAP=sound("snap"),CAST=sound("cast"),BITE=sound("bite"),DEATH=sound("death");
    private static final ModConfigSpec.Builder CFG=new ModConfigSpec.Builder();
    static final ModConfigSpec.IntValue DELAY=CFG.comment("Minimum accumulated seconds underground before an encounter warning. Adds up to the same amount at random.").defineInRange("firstWarning",300,5,86400);
    static final ModConfigSpec.IntValue HEIGHT=CFG.defineInRange("maximumSpawnY",40,-64,320);
    static final ModConfigSpec.IntValue MAX=CFG.defineInRange("maximumHunters",3,0,16);
    static final ModConfigSpec.IntValue DARK=CFG.defineInRange("maximumBlockLight",7,0,15);
    static final ModConfigSpec.IntValue WATCH=CFG.comment("Minimum stalking time. A random 0-12 seconds is added.").defineInRange("stalkSeconds",18,3,180);
    static final ModConfigSpec.IntValue SHORE=CFG.defineInRange("shorePatienceSeconds",18,4,120);
    static final ModConfigSpec.IntValue MEMORY=CFG.defineInRange("lostTrailSeconds",60,4,90);
    static final ModConfigSpec.IntValue BUDGET=CFG.comment("Maximum expanded cells per primary route search.").defineInRange("searchBudget",256,64,768);
    static final ModConfigSpec.BooleanValue BREAK=CFG.comment("Four strikes on recent player barricades and closed doors. Also respects mobGriefing and destruction events.").define("breakBarricades",true);
    static final int DAMAGE=18;
    static final ModConfigSpec.IntValue FOCUS=CFG.comment("Chance of turning the captive's first-person view toward Vorax during a throw. Set to zero to disable view turns, including executions.").defineInRange("grabLookPercent",60,0,100);
    static final ModConfigSpec.IntValue GRABS=CFG.defineInRange("grabPercent",27,0,100);
    static final ModConfigSpec.BooleanValue DOLL=CFG.define("impactRagdoll",true);
    static final ModConfigSpec.BooleanValue FEED=CFG.comment("Vorax can stalk an ordinary adult zombie in darkness and leave temporary remains.").define("feedOnZombies",true);
    static final ModConfigSpec SPEC=CFG.build();
    public Vorax(IEventBus bus,ModContainer container){
        ENTITIES.register(bus); ITEMS.register(bus); SOUNDS.register(bus); EFFECTS.register(bus);
        bus.addListener(Vorax::creativeItems);
        bus.addListener(Vorax::attributes);
        container.registerConfig(ModConfig.Type.SERVER,SPEC,ID+"-server.toml");
        var game=NeoForge.EVENT_BUS;
        game.addListener(Encounter::tick);
        game.addListener(net.neoforged.bus.api.EventPriority.LOWEST,Encounter::place);
        game.addListener(net.neoforged.bus.api.EventPriority.LOWEST,Encounter::dig);
        game.addListener(net.neoforged.bus.api.EventPriority.LOWEST,Encounter::startDig);
        game.addListener(Encounter::activity);
        game.addListener(Encounter::join);game.addListener(Encounter::leave);
        game.addListener(Encounter::commands);game.addListener(Encounter::stop);
        game.addListener(Impact::tick);game.addListener(Impact::fall);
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

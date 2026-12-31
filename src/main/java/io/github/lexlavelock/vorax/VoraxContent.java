package io.github.lexlavelock.vorax;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.common.ModConfigSpec;
import java.util.function.Supplier;

/** Registry names and gameplay tuning are identical on both loaders. */
abstract class VoraxContent {
    public static final String ID="vorax";
    static final DeferredRegister<SoundEvent> SOUNDS=DeferredRegister.create(Registries.SOUND_EVENT,ID);
    private static Supplier<SoundEvent> sound(String name){
        return SOUNDS.register(name,()->SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(ID,name)));
    }
    static final Supplier<SoundEvent> RUMBLE=sound("rumble"),SNARL=sound("snarl"),LURKING=sound("lurking"),
        SCREAM=sound("scream"),GROWLING=sound("growling"),MUTTER=sound("mutter"),WARNING=sound("warning"),NEARBY=sound("nearby");
    static final Supplier<SoundEvent> SCRAPE=sound("scrape"),BREATH=sound("breath"),CRY=sound("cry"),HUNT=sound("hunt"),SNIFF=sound("sniff"),
        RAGE=sound("rage"),CRACK=sound("blow"),POUNCE=sound("pounce"),GRIP=sound("grip"),HURT=sound("hurt"),
        ECHO=sound("echo"),RATTLE=sound("rattle"),SNAP=sound("snap"),CAST=sound("cast"),BITE=sound("bite"),DEATH=sound("death");
    static final ModConfigSpec.Builder CFG=new ModConfigSpec.Builder();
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
    static final ModConfigSpec.BooleanValue FEED=CFG.comment("Vorax can stalk an ordinary adult zombie in darkness and leave temporary remains.").define("feedOnZombies",true);
    static final ModConfigSpec.BooleanValue DOLL=CFG.define("impactRagdoll",true);
    static final ModConfigSpec.BooleanValue SCAVENGE=CFG.comment("Vorax can feed at the body of a player he killed while they remain on the death screen. Requires Ragdollified.").define("feedOnRagdolls",true);
    static final ModConfigSpec SPEC=CFG.build();
}

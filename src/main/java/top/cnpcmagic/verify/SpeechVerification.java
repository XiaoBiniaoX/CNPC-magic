package top.cnpcmagic.verify;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.ServerChatEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import noppes.npcs.CustomEntities;
import noppes.npcs.CustomNpcs;
import top.cnpcmagic.CNPCMagic;
import top.cnpcmagic.casting.SpellEvent;
import top.cnpcmagic.data.MagicDataStore;
import top.cnpcmagic.data.MagicRule;
import top.cnpcmagic.provider.*;
import top.cnpcmagic.server.MagicCombatHandler;

import java.util.*;

/** Isolated regression observes real CNPC speech events from both scheduler paths. */
public final class SpeechVerification {
    private static final List<String> SPOKEN = new ArrayList<>();
    private static final String[] LINES = {"SPEECH_VERIFY_准备好了！", "SPEECH_VERIFY_接招！", "SPEECH_VERIFY_结束了！"};
    private static final UUID[] NPCS = {UUID.fromString("15000000-0000-4000-8000-000000000001"), UUID.fromString("15000000-0000-4000-8000-000000000002")};
    private static void check(boolean value, String message) { if (!value) throw new IllegalStateException(message); }

    @SubscribeEvent public static void chat(ServerChatEvent event) {
        if (event.getRawText().startsWith("SPEECH_VERIFY_")) SPOKEN.add(event.getRawText());
    }
    @SubscribeEvent public static void veto(SpellEvent.Before event) {
        if (event.context.spellId().equals("speech_probe:veto")) event.setCanceled(true);
    }

    static void run(ServerLevel world, boolean reload) {
        MagicDataStore store = MagicDataStore.get(world.getServer());
        if (reload) {
            for (int i = 0; i < NPCS.length; i++) {
                MagicRule saved = store.getRules(NPCS[i], "speech_probe").get(0);
                check(saved.speechEnabled && saved.independent == (i == 1) && Arrays.equals(saved.speechLines, LINES), "speech survives CNPCplus disk reload");
            }
            CNPCMagic.LOGGER.info("REWRITE PASS speech: both per-entry switches and all three Unicode lines survived real restart");
            return;
        }
        int[] starts = {0};
        MagicProviders.register(new MagicProvider() {
            public String getId() { return "speech_probe"; }
            public boolean isValidSpell(String id) { return id.startsWith("speech_probe:"); }
            public int getMaxLevel(String id) { return 1; }
            public MagicCast startCast(LivingEntity caster, String id, int level, LivingEntity target) {
                if (id.endsWith(":reject")) return null;
                starts[0]++;
                return new MagicCast() {
                    public boolean tick(LivingEntity c, LivingEntity t) { return false; }
                    public boolean wasSuccessful() { return false; }
                    public void cancel(LivingEntity c) {}
                };
            }
        });
        boolean nativeChatEvents = CustomNpcs.NpcSpeachTriggersChatEvent;
        CustomNpcs.NpcSpeachTriggersChatEvent = true;
        MinecraftForge.EVENT_BUS.register(SpeechVerification.class);
        try {
            for (int mode = 0; mode < NPCS.length; mode++) {
                var npc = CustomEntities.entityCustomNpc.create(world);
                var target = EntityType.HUSK.create(world);
                npc.setUUID(NPCS[mode]); npc.moveTo(0, 90, 0, 0, 0); target.moveTo(4, 90, 0, 0, 0); npc.setTarget(target);
                npc.getRandom().setSeed(1500 + mode);
                MagicRule rule = new MagicRule(); rule.spellId = "speech_probe:cast"; rule.enabled = true; rule.independent = mode == 1;
                rule.conditions.enabled.clear(); System.arraycopy(LINES, 0, rule.speechLines, 0, 3);
                store.setRules(npc.getUUID(), "speech_probe", List.of(rule));
                try {
                    SPOKEN.clear(); int before = starts[0];
                    MagicCombatHandler.onLivingTick(new LivingEvent.LivingTickEvent(npc));
                    check(starts[0] == before + 1 && SPOKEN.isEmpty(), "speech defaults off " + mode);
                    rule.speechEnabled = true;
                    Set<String> observed = new HashSet<>();
                    for (int repeat = 0; repeat < 64; repeat++) {
                        MagicCombatHandler.reset(npc); SPOKEN.clear(); before = starts[0];
                        MagicCombatHandler.onLivingTick(new LivingEvent.LivingTickEvent(npc));
                        check(starts[0] == before + 1 && SPOKEN.size() == 1 && Arrays.asList(LINES).contains(SPOKEN.get(0)), "one native line per accepted cast " + mode);
                        observed.add(SPOKEN.get(0));
                        MagicCombatHandler.onLivingTick(new LivingEvent.LivingTickEvent(npc));
                        check(SPOKEN.size() == 1, "continuous cast never repeats speech " + mode);
                    }
                    check(observed.size() == 3, "all three lines selected independently " + mode);
                    rule.speechLines[0] = ""; rule.speechLines[1] = "  ";
                    MagicCombatHandler.reset(npc); SPOKEN.clear();
                    MagicCombatHandler.onLivingTick(new LivingEvent.LivingTickEvent(npc));
                    check(SPOKEN.equals(List.of(LINES[2])), "blank entries skipped " + mode);
                    rule.speechLines[2] = "";
                    MagicCombatHandler.reset(npc); SPOKEN.clear(); before = starts[0];
                    MagicCombatHandler.onLivingTick(new LivingEvent.LivingTickEvent(npc));
                    check(starts[0] == before + 1 && SPOKEN.isEmpty(), "all blank still casts silently " + mode);
                    System.arraycopy(LINES, 0, rule.speechLines, 0, 3);
                    for (String id : List.of("speech_probe:reject", "speech_probe:veto")) {
                        MagicCombatHandler.reset(npc); SPOKEN.clear(); rule.spellId = id;
                        MagicCombatHandler.onLivingTick(new LivingEvent.LivingTickEvent(npc));
                        check(SPOKEN.isEmpty(), "rejected or vetoed cast stays silent " + mode + " " + id);
                    }
                    rule.spellId = "speech_probe:cast"; rule.enabled = false;
                    MagicCombatHandler.reset(npc); SPOKEN.clear(); before = starts[0];
                    MagicCombatHandler.onLivingTick(new LivingEvent.LivingTickEvent(npc));
                    check(starts[0] == before && SPOKEN.isEmpty(), "disabled rule stays silent " + mode);
                    rule.enabled = true;
                    var duplicate = MagicRule.load(rule.save());
                    check(duplicate.equals(rule) && duplicate.hashCode() == rule.hashCode(), "speech NBT roundtrip " + mode);
                    duplicate.speechLines[0] = "changed";
                    check(!duplicate.equals(rule) && rule.speechLines[0].equals(LINES[0]), "duplicate edits stay isolated " + mode);
                    duplicate = MagicRule.load(rule.save()); duplicate.speechEnabled = false;
                    check(!duplicate.equals(rule), "switch participates in save change detection " + mode);
                    CompoundTag legacy = rule.save(); legacy.remove("speechEnabled"); legacy.remove("speechLines");
                    var old = MagicRule.load(legacy);
                    check(!old.speechEnabled && Arrays.stream(old.speechLines).allMatch(String::isEmpty), "legacy rules remain silent " + mode);
                } finally { MagicCombatHandler.reset(npc); }
            }
            store.flush();
            CNPCMagic.LOGGER.info("REWRITE PASS speech: ordered/independent 128 random native speech events, once per cast, blank/off/rejected/vetoed rules, duplicate isolation and CNPCplus save");
        } finally {
            MinecraftForge.EVENT_BUS.unregister(SpeechVerification.class);
            CustomNpcs.NpcSpeachTriggersChatEvent = nativeChatEvents;
            SPOKEN.clear();
        }
    }
}

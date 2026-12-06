package top.cnpcmagic.data;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.util.math.MathHelper;
import noppes.npcs.entity.EntityNPCInterface;
import top.cnpcmagic.wizardry.WizardrySpells;

public final class MagicRule {
    public static final int MAX_LEVEL = 100;
    public static final int MAX_CASTS = 100;
    public static final int MAX_COOLDOWN_TICKS = 72000;
    public static final int MAX_RANGE = 64;
    public static final int DEFAULT_DURATION_TICKS = 50;
    public static final int MAX_DURATION_TICKS = 72000;
    public static final int SPEECH_LINES = 3;
    public static final int MAX_SPEECH_LENGTH = 256;

    public String spellId = "";
    public int level = 1;
    public int casts = 3;
    public int cooldownTicks = 200;
    public int range = 6;
    public int durationTicks = DEFAULT_DURATION_TICKS;
    public boolean enabled;
    public boolean independent;
    public final String[] speech = new String[SPEECH_LINES];

    public MagicRule() {
        java.util.Arrays.fill(speech, "");
    }

    public NBTTagCompound write() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("spell", spellId == null ? "" : spellId);
        tag.setInteger("level", level);
        tag.setInteger("casts", casts);
        tag.setInteger("cooldown", cooldownTicks);
        tag.setInteger("range", range);
        tag.setInteger("duration", durationTicks);
        tag.setBoolean("enabled", enabled);
        tag.setBoolean("independent", independent);
        NBTTagList lines = new NBTTagList();
        for (String line : speech) lines.appendTag(new NBTTagString(line));
        tag.setTag("speech", lines);
        return tag;
    }

    public static MagicRule read(NBTTagCompound tag) {
        MagicRule rule = new MagicRule();
        rule.spellId = tag.getString("spell");
        rule.level = tag.hasKey("level", 3) ? tag.getInteger("level") : 1;
        rule.casts = tag.hasKey("casts", 3) ? tag.getInteger("casts") : 3;
        rule.cooldownTicks = tag.hasKey("cooldown", 3) ? tag.getInteger("cooldown") : 200;
        rule.range = tag.hasKey("range", 3) ? tag.getInteger("range") : 6;
        rule.durationTicks = tag.hasKey("duration", 3)
            ? MathHelper.clamp(tag.getInteger("duration"), 1, MAX_DURATION_TICKS) : DEFAULT_DURATION_TICKS;
        rule.enabled = tag.getBoolean("enabled");
        rule.independent = tag.getBoolean("independent");
        NBTTagList lines = tag.getTagList("speech", 8);
        for (int i = 0; i < SPEECH_LINES; i++) {
            String line = lines.getStringTagAt(i);
            rule.speech[i] = line.substring(0, Math.min(line.length(), MAX_SPEECH_LENGTH)).trim();
        }
        return rule;
    }

    public MagicRule sanitize(EntityNPCInterface npc) {
        if (spellId == null || spellId.length() > 128 || !WizardrySpells.isSupported(spellId, npc)) {
            spellId = "";
            enabled = false;
        }
        level = MathHelper.clamp(level, 1, MAX_LEVEL);
        casts = MathHelper.clamp(casts, 1, MAX_CASTS);
        cooldownTicks = MathHelper.clamp(cooldownTicks, 0, MAX_COOLDOWN_TICKS);
        range = MathHelper.clamp(range, 1, MAX_RANGE);
        durationTicks = MathHelper.clamp(durationTicks, 1, MAX_DURATION_TICKS);
        return this;
    }
}

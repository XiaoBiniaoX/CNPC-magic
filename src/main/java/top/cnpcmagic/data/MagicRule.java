package top.cnpcmagic.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import top.cnpcmagic.provider.MagicProvider;

public class MagicRule {
    public static final int MAX_CASTS = 100;
    public static final int MAX_COOLDOWN_TICKS = 72000;
    public static final int MAX_RANGE = 64;
    public static final int MAX_SPEECH_LENGTH = 256;

    public String spellId = "";
    public int level = 1;
    public int casts = 3;
    public int cooldownTicks = 200;
    public int range = 6;
    public int sequence = -1;
    public boolean enabled = false;
    public boolean independent = false;
    public boolean speechEnabled = false;
    public final String[] speechLines = {"", "", ""};
    public RuleConditions conditions = new RuleConditions();

    public int sequenceOrder() { return sequence < 0 ? Integer.MAX_VALUE : sequence; }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof MagicRule rule)) return false;
        return level == rule.level && casts == rule.casts && cooldownTicks == rule.cooldownTicks && sequence == rule.sequence
            && range == rule.range && enabled == rule.enabled && independent == rule.independent
            && speechEnabled == rule.speechEnabled && java.util.Arrays.equals(speechLines, rule.speechLines)
            && java.util.Objects.equals(spellId == null ? "" : spellId, rule.spellId == null ? "" : rule.spellId)
            && conditions.save().equals(rule.conditions.save());
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hash(spellId, level, casts, cooldownTicks, range, sequence, enabled, independent,
            speechEnabled, java.util.Arrays.hashCode(speechLines), conditions.save());
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("spell", spellId == null ? "" : spellId);
        tag.putInt("level", level);
        tag.putInt("casts", casts);
        tag.putInt("cooldown", cooldownTicks);
        tag.putInt("range", range);
        tag.putInt("sequence", sequence);
        tag.putBoolean("enabled", enabled);
        tag.putBoolean("independent", independent);
        tag.putBoolean("speechEnabled", speechEnabled);
        var lines = new net.minecraft.nbt.ListTag();
        for (String line : speechLines) lines.add(net.minecraft.nbt.StringTag.valueOf(line));
        tag.put("speechLines", lines);
        tag.put("conditions", conditions.save());
        return tag;
    }

    public static MagicRule load(CompoundTag tag) {
        MagicRule rule = new MagicRule();
        rule.spellId = tag.getString("spell");
        rule.level = tag.getInt("level");
        rule.casts = tag.getInt("casts");
        rule.cooldownTicks = tag.getInt("cooldown");
        rule.range = tag.getInt("range");
        rule.sequence = tag.contains("sequence", net.minecraft.nbt.Tag.TAG_INT) ? tag.getInt("sequence") : -1;
        rule.enabled = tag.getBoolean("enabled");
        rule.independent = tag.getBoolean("independent");
        rule.speechEnabled = tag.getBoolean("speechEnabled");
        var lines = tag.getList("speechLines", net.minecraft.nbt.Tag.TAG_STRING);
        for (int i = 0; i < Math.min(lines.size(), rule.speechLines.length); i++) {
            String line = lines.getString(i);
            rule.speechLines[i] = line.substring(0, Math.min(line.length(), MAX_SPEECH_LENGTH));
        }
        if (tag.contains("conditions", 10)) rule.conditions = RuleConditions.load(tag.getCompound("conditions"));
        return rule;
    }

    public MagicRule sanitize(MagicProvider provider) {
        if (spellId == null) {
            spellId = "";
        }
        if (!spellId.isEmpty() && !provider.isValidSpell(spellId)) {
            spellId = "";
        }
        int maxLevel = spellId.isEmpty() ? 1 : Math.max(1, provider.getMaxLevel(spellId));
        level = Mth.clamp(level, 1, maxLevel);
        casts = Mth.clamp(casts, 1, MAX_CASTS);
        cooldownTicks = Mth.clamp(cooldownTicks, 0, MAX_COOLDOWN_TICKS);
        range = Mth.clamp(range, 1, MAX_RANGE);
        sequence = Mth.clamp(sequence, -1, 255);
        return this;
    }
}

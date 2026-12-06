package top.cnpcmagic.client.gui;

import net.minecraft.network.chat.Component;
import top.cnpcmagic.data.MagicRule;

/** Per-entry speech stays in the main editor's draft until Save is pressed. */
final class SpeechEditor extends EditorScreen {
    final MagicRule rule;
    private final String spellName;

    SpeechEditor(GuiNpcMagic parent, MagicRule rule) {
        super(parent, "speech"); this.rule = rule; this.spellName = parent.name(rule.spellId);
    }

    @Override protected void init() {
        super.init();
        int w = Math.min(520, width - 36), x = (width - w) / 2;
        labels.add(new Label(x, 48, Component.literal(spellName)));
        segments(x, 70, w, new String[]{"speechDisabled", "speechRandom"}, rule.speechEnabled ? 1 : 0,
            i -> rule.speechEnabled = i == 1);
        label(x, 102, "speechHint");
        for (int i = 0; i < rule.speechLines.length; i++) {
            int index = i;
            field(x, 126 + i * 28, w, "speechLine" + (i + 1), rule.speechLines[i],
                value -> rule.speechLines[index] = value).setMaxLength(MagicRule.MAX_SPEECH_LENGTH);
        }
    }
}

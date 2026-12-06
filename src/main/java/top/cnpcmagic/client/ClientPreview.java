package top.cnpcmagic.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.nbt.NBTTagCompound;
import top.cnpcmagic.client.gui.GuiMagicPreview;

public final class ClientPreview {
    private static String npcId = "";
    private static GuiMagicPreview screen;
    private static GuiScreen editor;

    private ClientPreview() {
    }

    public static void handle(String id, String status) {
        Minecraft minecraft = Minecraft.getMinecraft();
        if ("READY".equals(status)) {
            npcId = id == null ? "" : id;
            editor = minecraft.currentScreen;
            screen = new GuiMagicPreview();
            minecraft.displayGuiScreen(screen);
        } else if (screen != null && npcId.equals(id)) {
            screen.setStatus(status);
            if ("RETURNED".equals(status)) {
                GuiScreen returning = editor;
                boolean showing = minecraft.currentScreen == screen;
                screen = null;
                editor = null;
                if (showing) minecraft.displayGuiScreen(returning);
            }
        }
    }

    public static void scene(NBTTagCompound data) {
        if (screen != null && data != null && npcId.equals(data.getString("npc"))) screen.scene(data);
    }

    public static void closed(GuiMagicPreview closing) {
        if (screen == closing) {
            screen = null;
            editor = null;
        }
    }

    public static String getNpcId() {
        return npcId;
    }
}

package top.cnpcmagic.client.gui;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.text.translation.I18n;
import net.minecraft.nbt.NBTTagCompound;
import top.cnpcmagic.client.ClientPreview;
import top.cnpcmagic.client.PreviewScene;
import top.cnpcmagic.network.C2SPreviewStop;
import top.cnpcmagic.network.NetworkHandler;

/** Dedicated display scene; the connected player stays in the original world. */
public final class GuiMagicPreview extends GuiScreen {
    private String status = "cnpcmagic.preview.running";
    private final PreviewScene scene = new PreviewScene();

    @Override
    public void initGui() {
        buttonList.clear();
        buttonList.add(new GuiButton(0, 8, height - 28, 84, 20, I18n.translateToLocal("cnpcmagic.gui.return")));
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawRect(0, 0, width, height, 0xFF202824);
        scene.draw(width, height, partialTicks);
        drawString(fontRenderer, I18n.translateToLocal(status), 12, 13, 0xFFFFFFFF);
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    public void scene(NBTTagCompound data) {
        scene.accept(data);
    }

    @Override
    public void updateScreen() {
        scene.tick();
    }

    @Override
    public void onGuiClosed() {
        scene.close();
        ClientPreview.closed(this);
        if (mc.getConnection() != null) NetworkHandler.CHANNEL.sendToServer(new C2SPreviewStop());
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id == 0) NetworkHandler.CHANNEL.sendToServer(new C2SPreviewStop());
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws java.io.IOException {
        if (keyCode == 1) {
            NetworkHandler.CHANNEL.sendToServer(new C2SPreviewStop());
            return;
        }
        super.keyTyped(typedChar, keyCode);
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    public void setStatus(String value) {
        if ("COMPLETE".equals(value)) status = "cnpcmagic.preview.complete";
        else if ("FAILED".equals(value)) status = "cnpcmagic.preview.failed";
        else if ("READY".equals(value)) status = "cnpcmagic.preview.running";
    }
}

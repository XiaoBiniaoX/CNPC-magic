package top.cnpcmagic.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fml.common.network.ByteBufUtils;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;
import top.cnpcmagic.client.ClientPreview;

/** Preview data has its own channel; vanilla world/player packets never enter the preview scene. */
public final class S2CPreviewScene implements IMessage {
    private NBTTagCompound scene;

    public S2CPreviewScene() {}

    public S2CPreviewScene(NBTTagCompound scene) {
        this.scene = scene;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        scene = ByteBufUtils.readTag(buf);
    }

    @Override
    public void toBytes(ByteBuf buf) {
        ByteBufUtils.writeTag(buf, scene);
    }

    public static final class Handler implements IMessageHandler<S2CPreviewScene, IMessage> {
        @Override
        public IMessage onMessage(S2CPreviewScene message, MessageContext context) {
            Minecraft.getMinecraft().addScheduledTask(() -> ClientPreview.scene(message.scene));
            return null;
        }
    }
}

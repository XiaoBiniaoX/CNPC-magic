package top.cnpcmagic.server;

import net.minecraft.world.DimensionType;
import net.minecraft.world.WorldProviderSurface;

/** Keeps preview region and MapStorage files outside the ordinary world's directory. */
public final class MagicPreviewWorldProvider extends WorldProviderSurface {
    @Override
    public DimensionType getDimensionType() {
        return MagicPreview.DIMENSION_TYPE;
    }

    @Override
    public String getSaveFolder() {
        return MagicPreview.getSaveFolder(world);
    }
}

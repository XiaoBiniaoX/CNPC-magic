package top.cnpcmagic.client;

import electroblob.wizardry.spell.Spell;
import electroblob.wizardry.entity.living.ISpellCaster;
import electroblob.wizardry.registry.Spells;
import electroblob.wizardry.util.SpellModifiers;
import io.netty.buffer.Unpooled;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.particle.ParticleManager;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.item.EntityArmorStand;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.network.Packet;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.datasync.EntityDataManager;
import net.minecraft.util.EnumHand;
import net.minecraft.util.EnumParticleTypes;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.EnumDifficulty;
import net.minecraft.world.GameType;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import org.lwjgl.opengl.GL11;
import net.minecraftforge.fml.common.registry.IEntityAdditionalSpawnData;
import top.cnpcmagic.wizardry.WizardrySpells;
import top.cnpcmagic.wizardry.MagicCasterAccess;

/** A detached display world. It never replaces the connection's world or the real player. */
public final class PreviewScene {
    private final Minecraft mc = Minecraft.getMinecraft();
    private final SceneWorld world = new SceneWorld();
    private final ParticleManager particles = new ParticleManager(world, mc.getTextureManager());
    private final Entity camera = new EntityArmorStand(world);
    private Spell spell;
    private SpellModifiers modifiers;
    private int casterId;
    private int targetId;
    private int castTicks;
    private boolean casting;
    private boolean castShown;
    private boolean initialized;

    public void accept(NBTTagCompound scene) {
        inScene(() -> {
            int origin = scene.getInteger("originX");
            if (!initialized) {
                for (int x = -2; x <= 2; x++) {
                    for (int z = -2; z <= 2; z++) world.doPreChunk((origin >> 4) + x, z, true);
                }
                for (int x = -8; x <= 8; x++) {
                    for (int z = -14; z <= 14; z++) {
                        world.setBlockState(new BlockPos(origin + x, 63, z), Blocks.STONE.getDefaultState(), 2);
                    }
                }
                camera.setLocationAndAngles(origin + 0.5, 64, 3.5, 125, 20);
                camera.lastTickPosX = camera.prevPosX = camera.posX;
                camera.lastTickPosY = camera.prevPosY = camera.posY;
                camera.lastTickPosZ = camera.prevPosZ = camera.posZ;
                initialized = true;
            }
            NBTTagList entries = scene.getTagList("entities", 10);
            Set<Integer> present = new HashSet<>();
            for (int i = 0; i < entries.tagCount(); i++) {
                NBTTagCompound data = entries.getCompoundTagAt(i);
                int id = data.getInteger("sceneId");
                present.add(id);
                Entity entity = world.getEntityByID(id);
                if (entity == null) {
                    entity = EntityList.createEntityFromNBT(data, world);
                    if (entity == null) continue;
                    world.addEntityToWorld(id, entity);
                } else {
                    entity.readFromNBT(data);
                }
                entity.ticksExisted = data.getInteger("sceneAge");
                PacketBuffer buffer = new PacketBuffer(Unpooled.wrappedBuffer(data.getByteArray("sceneMetadata")));
                try {
                    entity.getDataManager().setEntryValues(EntityDataManager.readEntries(buffer));
                } catch (IOException error) {
                    throw new IllegalArgumentException("Invalid preview entity metadata", error);
                } finally {
                    buffer.release();
                }
                if (entity instanceof IEntityAdditionalSpawnData && data.hasKey("sceneSpawnData")) {
                    buffer = new PacketBuffer(Unpooled.wrappedBuffer(data.getByteArray("sceneSpawnData")));
                    try {
                        ((IEntityAdditionalSpawnData) entity).readSpawnData(buffer);
                    } finally {
                        buffer.release();
                    }
                }
                entity.lastTickPosX = entity.prevPosX = entity.posX;
                entity.lastTickPosY = entity.prevPosY = entity.posY;
                entity.lastTickPosZ = entity.prevPosZ = entity.posZ;
                if (entity instanceof EntityLivingBase) {
                    EntityLivingBase living = (EntityLivingBase) entity;
                    living.prevRotationYawHead = living.rotationYawHead = entity.rotationYaw;
                    living.prevRenderYawOffset = living.renderYawOffset = entity.rotationYaw;
                }
            }
            for (Entity entity : new ArrayList<>(world.loadedEntityList)) {
                if (!present.contains(entity.getEntityId())) world.removeEntityFromWorld(entity.getEntityId());
            }
            spell = WizardrySpells.get(scene.getString("spell"));
            modifiers = new SpellModifiers().set(SpellModifiers.POTENCY, scene.getInteger("level"), true);
            casterId = scene.getInteger("caster");
            targetId = scene.getInteger("target");
            casting = scene.getBoolean("casting");
            world.setTotalWorldTime(scene.getInteger("ticks"));
            castTicks = Math.max(0, scene.getInteger("ticks") - 30);
            Entity actor = world.getEntityByID(casterId);
            if (actor instanceof ISpellCaster) {
                ((ISpellCaster) actor).setContinuousSpell(casting && spell.isContinuous ? spell : Spells.none);
                ((ISpellCaster) actor).setSpellCounter(castTicks);
                ((MagicCasterAccess) actor).cnpcmagic$setModifiers(modifiers);
                ((MagicCasterAccess) actor).cnpcmagic$setSpellTargetId(targetId);
            }
            // Non-continuous casts can complete between two scene updates.
            if (!castShown && scene.getInteger("ticks") >= 30) {
                castShown = true;
                castVisuals(0);
            }
        });
    }

    public void tick() {
        inScene(() -> {
            world.setTotalWorldTime(world.getTotalWorldTime() + 1);
            for (Entity entity : new ArrayList<>(world.loadedEntityList)) {
                // Actors are server-driven. Updating them here would also run NPC jobs/scripts a second time.
                if (!(entity instanceof EntityLivingBase)) entity.onUpdate();
            }
            if (casting && spell != null && spell.isContinuous) castVisuals(++castTicks);
            particles.updateEffects();
        });
    }

    private void castVisuals(int ticks) {
        Entity caster = world.getEntityByID(casterId);
        Entity target = world.getEntityByID(targetId);
        if (spell != null && caster instanceof EntityLiving && target instanceof EntityLivingBase) {
            spell.cast(world, (EntityLiving) caster, EnumHand.MAIN_HAND, ticks, (EntityLivingBase) target, modifiers);
        }
    }

    private void inScene(Runnable action) {
        WorldClient previousWorld = mc.world;
        ParticleManager previousParticles = mc.effectRenderer;
        Entity previousCamera = mc.getRenderViewEntity();
        mc.world = world;
        mc.effectRenderer = particles;
        mc.setRenderViewEntity(camera);
        try {
            action.run();
        } finally {
            mc.setRenderViewEntity(previousCamera);
            mc.effectRenderer = previousParticles;
            mc.world = previousWorld;
        }
    }

    public void draw(int width, int height, float partialTicks) {
        if (!initialized) return;
        RenderManager manager = mc.getRenderManager();
        Entity previousCamera = mc.getRenderViewEntity();
        boolean shadows = manager.isRenderShadow();
        double particleX = Particle.interpPosX, particleY = Particle.interpPosY, particleZ = Particle.interpPosZ;
        Vec3d particleDirection = Particle.cameraViewDir;
        GlStateManager.pushMatrix();
        GlStateManager.translate(width / 2.0, height * 0.64, 200);
        float scale = Math.min(width / 18.0F, height / 11.0F);
        GlStateManager.scale(scale, -scale, scale);
        GlStateManager.rotate(20, 1, 0, 0);
        GlStateManager.rotate(-55, 0, 1, 0);
        GlStateManager.enableDepth();
        GlStateManager.disableCull();
        try {
            inScene(() -> {
                manager.cacheActiveRenderInfo(world, mc.fontRenderer, camera, null, mc.gameSettings, partialTicks);
                manager.setRenderPosition(camera.posX, camera.posY, camera.posZ);
                manager.setRenderShadow(false);
                GlStateManager.disableTexture2D();
                BufferBuilder buffer = Tessellator.getInstance().getBuffer();
                buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
                buffer.pos(-6, -0.01, -9).color(95, 108, 98, 255).endVertex();
                buffer.pos(-6, -0.01, 9).color(95, 108, 98, 255).endVertex();
                buffer.pos(6, -0.01, 9).color(95, 108, 98, 255).endVertex();
                buffer.pos(6, -0.01, -9).color(95, 108, 98, 255).endVertex();
                Tessellator.getInstance().draw();
                GlStateManager.enableTexture2D();
                RenderHelper.enableStandardItemLighting();
                OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240, 240);
                for (Entity entity : world.loadedEntityList) {
                    manager.renderEntity(entity, entity.posX - camera.posX, entity.posY - camera.posY,
                        entity.posZ - camera.posZ, entity.rotationYaw, partialTicks, false);
                }
                RenderHelper.disableStandardItemLighting();
                ActiveRenderInfo.updateRenderInfo(camera, false);
                // Layer 3 does not initialize these itself; linked Wizardry beams use them directly.
                Particle.interpPosX = camera.posX;
                Particle.interpPosY = camera.posY;
                Particle.interpPosZ = camera.posZ;
                Particle.cameraViewDir = camera.getLook(partialTicks);
                particles.renderLitParticles(camera, partialTicks);
                particles.renderParticles(camera, partialTicks);
            });
        } finally {
            Particle.interpPosX = particleX;
            Particle.interpPosY = particleY;
            Particle.interpPosZ = particleZ;
            Particle.cameraViewDir = particleDirection;
            manager.setRenderShadow(shadows);
            manager.cacheActiveRenderInfo(mc.world, mc.fontRenderer, previousCamera, null, mc.gameSettings, partialTicks);
            if (previousCamera != null) {
                manager.setRenderPosition(previousCamera.lastTickPosX + (previousCamera.posX - previousCamera.lastTickPosX) * partialTicks,
                    previousCamera.lastTickPosY + (previousCamera.posY - previousCamera.lastTickPosY) * partialTicks,
                    previousCamera.lastTickPosZ + (previousCamera.posZ - previousCamera.lastTickPosZ) * partialTicks);
                ActiveRenderInfo.updateRenderInfo(previousCamera, false);
            }
            RenderHelper.disableStandardItemLighting();
            GlStateManager.enableCull();
            GlStateManager.disableDepth();
            GlStateManager.color(1, 1, 1, 1);
            GlStateManager.popMatrix();
        }
    }

    public void close() {
        particles.clearEffects(null);
    }

    private final class SceneWorld extends WorldClient {
        private SceneWorld() {
            super(null, new WorldSettings(0, GameType.CREATIVE, false, false, WorldType.FLAT),
                0, EnumDifficulty.NORMAL, Minecraft.getMinecraft().profiler);
        }

        @Override public void sendPacketToServer(Packet<?> packet) {}
        @Override public void sendQuittingDisconnectingPacket() {}

        @Override
        public void spawnParticle(EnumParticleTypes type, boolean ignoreRange, double x, double y, double z,
                                  double vx, double vy, double vz, int... parameters) {
            particles.spawnEffectParticle(type.getParticleID(), x, y, z, vx, vy, vz, parameters);
        }

        @Override
        public void spawnParticle(EnumParticleTypes type, double x, double y, double z,
                                  double vx, double vy, double vz, int... parameters) {
            particles.spawnEffectParticle(type.getParticleID(), x, y, z, vx, vy, vz, parameters);
        }
    }
}

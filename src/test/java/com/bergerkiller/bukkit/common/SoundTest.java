package com.bergerkiller.bukkit.common;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.bergerkiller.bukkit.common.internal.CommonBootstrap;
import com.bergerkiller.bukkit.common.utils.MaterialUtil;
import com.bergerkiller.bukkit.common.wrappers.Holder;
import com.bergerkiller.generated.net.minecraft.resources.IdentifierHandle;
import com.bergerkiller.generated.net.minecraft.sounds.SoundEventHandle;
import com.bergerkiller.mountiplex.MountiplexUtil;
import com.bergerkiller.mountiplex.conversion.Conversion;
import com.bergerkiller.mountiplex.conversion.Converter;
import com.bergerkiller.mountiplex.conversion.type.AnnotatedConverter;
import com.bergerkiller.mountiplex.reflection.declarations.TypeDeclaration;
import com.bergerkiller.mountiplex.reflection.resolver.Resolver;
import org.junit.Test;

import com.bergerkiller.bukkit.common.internal.CommonCapabilities;
import com.bergerkiller.bukkit.common.resources.ResourceKey;
import com.bergerkiller.bukkit.common.resources.SoundEffect;
import com.bergerkiller.bukkit.common.wrappers.BlockData;
import com.bergerkiller.generated.net.minecraft.world.level.block.sounds.BlockSoundSetHandle;
import com.bergerkiller.generated.org.bukkit.craftbukkit.CraftSoundHandle;

import java.lang.reflect.Field;
import java.util.Optional;

/**
 * Tests various sound resource key API's
 */
public class SoundTest {

    @Test
    public void testOptionalHolderConversion() throws ClassNotFoundException {
        if (!CommonBootstrap.evaluateMCVersion(">=", "1.18.2")) {
            return;
        }
        CommonBootstrap.initServer();
        Class<?> holderType = Resolver.loadClass("net.minecraft.core.Holder", false);
        SoundEventHandle sound = SoundEventHandle.createVariableRangeEvent(IdentifierHandle.createNew("test:holder_sound"));
        assertOptionalHolderConversion(holderType, SoundEventHandle.T.getType(), sound.getRaw());
    }

    private static void assertOptionalHolderConversion(Class<?> holderType, Class<?> valueType, Object value) {
        TypeDeclaration input = TypeDeclaration.createGeneric(Optional.class,
                TypeDeclaration.createGeneric(holderType, valueType));
        Converter<Object, Object> converter = Conversion.find(input, TypeDeclaration.fromClass(valueType));
        assertNotNull(converter);
        assertTrue(converter instanceof AnnotatedConverter);
        Object holder = Holder.directWrap(value, SoundEventHandle::createHandle).toRawHolder();
        assertSame(value, converter.convert(Optional.of(holder)));
        assertNull(converter.convert(Optional.empty()));
        assertNull(converter.convert(null));
    }

    @Test
    public void testSoundConstant() {
        assertEquals(IdentifierHandle.DEFAULT_NAMESPACE, SoundEffect.CLICK.getName().getNamespace());
        if (CommonCapabilities.KEYED_EFFECTS) {
            assertEquals("minecraft:ui.button.click", SoundEffect.CLICK.getPath());
            assertEquals("ui.button.click", SoundEffect.CLICK.getName().getName());
        } else {
            assertEquals("minecraft:random.click", SoundEffect.CLICK.getPath());
            assertEquals("random.click", SoundEffect.CLICK.getName().getName());
        }
    }

    @Test
    public void testBlockStepSound() {
        assertTrue(BlockSoundSetHandle.T.isAvailable());
        ResourceKey<SoundEffect> stepName = BlockData.fromMaterial(MaterialUtil.getFirst("GRASS_BLOCK", "LEGACY_GRASS")).getStepSound();
        if (CommonCapabilities.KEYED_EFFECTS) {
            assertEquals("minecraft:block.grass.step", stepName.getPath());
        } else {
            assertEquals("minecraft:step.grass", stepName.getPath());
        }
    }

    @Test
    public void testBlockPlaceSound() {
        assertTrue(BlockSoundSetHandle.T.isAvailable());
        ResourceKey<SoundEffect> stepName = BlockData.fromMaterial(MaterialUtil.getFirst("GRASS_BLOCK", "LEGACY_GRASS")).getPlaceSound();
        if (CommonCapabilities.KEYED_EFFECTS) {
            assertEquals("minecraft:block.grass.place", stepName.getPath());
        } else {
            assertEquals("minecraft:dig.grass", stepName.getPath());
        }
    }

    @Test
    public void testBukkitSoundConversion() {
        CommonBootstrap.initServer();

        org.bukkit.Sound sound;
        try {
            Field anvilField = org.bukkit.Sound.class.getField(CommonBootstrap.evaluateMCVersion(">=", "1.9")
                    ? "BLOCK_ANVIL_LAND"
                    : "ANVIL_LAND");
            sound = (org.bukkit.Sound) anvilField.get(null);
        } catch (Throwable t) {
            throw MountiplexUtil.uncheckedRethrow(t);
        }

        ResourceKey<SoundEffect> soundName = CraftSoundHandle.getSoundEffect(sound);

        assertEquals(CommonBootstrap.evaluateMCVersion(">=", "1.9")
                ? "minecraft:block.anvil.land"
                : "minecraft:random.anvil_land",
                soundName.getPath());
    }
}

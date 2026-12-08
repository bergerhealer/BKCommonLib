package com.bergerkiller.bukkit.common;

import static org.junit.Assert.*;

import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import com.bergerkiller.bukkit.common.internal.CommonBootstrap;
import com.bergerkiller.bukkit.common.internal.hooks.AdvancementDataPlayerHook;
import com.bergerkiller.bukkit.common.internal.logic.ScopedProblemReporterInit;
import com.bergerkiller.bukkit.common.wrappers.InteractionResult;
import com.bergerkiller.bukkit.common.wrappers.RelativeFlags;
import org.junit.Assert;
import org.junit.Test;

import com.bergerkiller.bukkit.common.conversion.blockstate.BlockStateConversion;
import com.bergerkiller.bukkit.common.internal.logic.BlockDataSerializer;
import com.bergerkiller.bukkit.common.internal.logic.EntityAddRemoveHandler;
import com.bergerkiller.bukkit.common.internal.logic.EntityMoveHandler;
import com.bergerkiller.bukkit.common.internal.logic.EntityTypingHandler;
import com.bergerkiller.bukkit.common.internal.logic.ItemVariantListHandler;
import com.bergerkiller.bukkit.common.internal.logic.LightingHandlerSelector;
import com.bergerkiller.bukkit.common.internal.logic.NullPacketDataSerializerInit;
import com.bergerkiller.bukkit.common.internal.logic.PlayerFileDataHandler;
import com.bergerkiller.bukkit.common.internal.logic.PortalHandler;
import com.bergerkiller.bukkit.common.internal.logic.RegionHandler;
import com.bergerkiller.bukkit.common.resources.DimensionType;
import com.bergerkiller.mountiplex.reflection.resolver.Resolver;

/**
 * Test the initialization of internally used logic helpers
 */
public class InternalLogicInitializeTest {

    @Test
    public void testBlockStateConversion() {
        assertNotNull(BlockStateConversion.INSTANCE);
    }

    @Test
    public void testEntityAddRemoveHandler() {
        assertNotNull(EntityAddRemoveHandler.INSTANCE);
        EntityAddRemoveHandler.INSTANCE.forceInitialization();
    }

    @Test
    public void testEntityTypingHandler() {
        assertNotNull(EntityTypingHandler.INSTANCE);
    }

    @Test
    public void testLightingHandler() {
        assertTrue(LightingHandlerSelector.INSTANCE.isFallbackInitialized());
    }

    @Test
    public void testRegionHandler() {
        assertNotNull(RegionHandler.INSTANCE);
        RegionHandler.INSTANCE.forceInitialization();
    }

    @Test
    public void testPlayerFileDataHandler() {
        assertNotNull(PlayerFileDataHandler.INSTANCE);
        PlayerFileDataHandler.INSTANCE.forceInitialization();
    }

    @Test
    public void testDimensionWrapper() {
        assertNotNull(DimensionType.OVERWORLD);
    }

    @Test
    public void testPortalHandler() {
        PortalHandler.INSTANCE.forceInitialization();
    }

    @Test
    public void testBlockDataSerializer() {
        assertNotNull(BlockDataSerializer.INSTANCE);
        BlockDataSerializer.INSTANCE.forceInitialization();
    }

    @Test
    public void testAdvancementsPlayerHook() {
        AdvancementDataPlayerHook.getAdvancementsInitFailure().ifPresent(Assert::fail);
    }

    @Test
    public void testEntityMoveHandler() {
        EntityMoveHandler.assertInitialized();
    }

    @Test
    public void testScopedProblemReporter() throws Exception {
        CommonBootstrap.initServer();
        if (!CommonBootstrap.evaluateMCVersion(">=", "1.21.6")) {
            return;
        }

        ScopedProblemReporterInit.initialize();
        Class<?> reporterType = Resolver.getClassByExactName(ScopedProblemReporterInit.CLASS_NAME);
        Class<?> problemType = Resolver.loadClass("net.minecraft.util.ProblemReporter$Problem", false);
        Class<?> collectorType = Resolver.loadClass("net.minecraft.util.ProblemReporter$Collector", false);
        assertNotNull(problemType);
        assertNotNull(collectorType);

        List<String> messages = new ArrayList<>();
        Logger logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override
            public void publish(LogRecord record) {
                messages.add(record.getMessage());
            }

            @Override
            public void flush() {}

            @Override
            public void close() {}
        });
        AutoCloseable reporter = (AutoCloseable) reporterType.getConstructor(Logger.class).newInstance(logger);
        reporter.close();
        assertTrue(messages.isEmpty());

        Object problem = Proxy.newProxyInstance(problemType.getClassLoader(), new Class<?>[] {problemType},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                    case "description":
                    case "descriptionWithLevel":
                        return "test serialization problem";
                    case "isError":
                    case "isFatal":
                        return true;
                    case "hashCode":
                        return System.identityHashCode(proxy);
                    case "equals":
                        return proxy == args[0];
                    case "toString":
                        return "test serialization problem";
                    default:
                        throw new UnsupportedOperationException(method.toString());
                    }
                });
        Resolver.resolveAndGetDeclaredMethod(collectorType, "report", problemType).invoke(reporter, problem);
        reporter.close();
        assertEquals(1, messages.size());
        assertTrue(messages.get(0).contains("test serialization problem"));
    }

    @Test
    public void testNullPacketDataSerializer() {
        // Only used on 1.17+, so skip test on older server versions
        if (CommonBootstrap.evaluateMCVersion("<", "1.17")) {
            return;
        }

        NullPacketDataSerializerInit.initialize();
        assertTrue(NullPacketDataSerializerInit.is_initialized);

        Class<?> nullPacketDataSerializerType = null;
        try {
            nullPacketDataSerializerType = Resolver.getClassByExactName(NullPacketDataSerializerInit.CLASS_NAME);
        } catch (ClassNotFoundException e) {
            fail("Runtime-generated NullPacketDataSerializer not found: " + NullPacketDataSerializerInit.CLASS_NAME);
        }

        Class<?> serializerType = Resolver.loadClass("net.minecraft.network.FriendlyByteBuf", false);
        assertNotNull(serializerType);

        java.lang.reflect.Field instanceField = null;
        Object nullPacketDataSerializer = null;
        try {
            instanceField = nullPacketDataSerializerType.getField("INSTANCE");
            assertTrue(Modifier.isStatic(instanceField.getModifiers()));
            nullPacketDataSerializer = instanceField.get(null);
        } catch (Throwable t) {
            t.printStackTrace();
            fail("Runtime-generated NullPacketDataSerializer class has no valid INSTANCE field");
        }

        assertTrue(serializerType.isAssignableFrom(instanceField.getType()));
        assertNotNull(nullPacketDataSerializer);
        assertTrue(serializerType.isAssignableFrom(nullPacketDataSerializer.getClass()));
    }

    @Test
    public void testItemVariantsInit() {
        assertNotNull(ItemVariantListHandler.INSTANCE);
    }

    @Test
    public void testRelativeFlagsInit() {
        Set<?> raw = RelativeFlags.toRawRelativeFlags(RelativeFlags.RELATIVE_ROTATION);
        assertEquals(RelativeFlags.RELATIVE_ROTATION, RelativeFlags.fromRawRelativeFlags(raw));
    }

    @Test
    public void testInteractionResultInit() {
        assertTrue(InteractionResult.SUCCESS.isTruthy());
    }
}

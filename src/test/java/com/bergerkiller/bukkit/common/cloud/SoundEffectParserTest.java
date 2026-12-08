package com.bergerkiller.bukkit.common.cloud;

import com.bergerkiller.bukkit.common.cloud.parsers.SoundEffectParser;
import com.bergerkiller.bukkit.common.internal.CommonBootstrap;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import org.incendo.cloud.CommandManager;
import org.incendo.cloud.SenderMapper;
import org.incendo.cloud.brigadier.CloudBrigadierManager;
import org.incendo.cloud.brigadier.argument.BrigadierMapping;
import org.incendo.cloud.execution.ExecutionCoordinator;
import org.incendo.cloud.internal.CommandRegistrationHandler;
import org.junit.Test;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

public class SoundEffectParserTest {
    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void testBrigadierMapping() throws Exception {
        CommonBootstrap.initServer();
        assumeTrue(CommonBootstrap.evaluateMCVersion(">=", "26.3"));

        CommandManager<Object> commands = new CommandManager<Object>(
                ExecutionCoordinator.simpleCoordinator(), CommandRegistrationHandler.nullCommandRegistrationHandler()) {
            @Override
            public boolean hasPermission(Object sender, String permission) {
                return true;
            }
        };
        CloudBrigadierManager<Object, Object> brigadier = new CloudBrigadierManager<>(commands, SenderMapper.identity());
        SoundEffectParser.registerBrigadier(brigadier);

        BrigadierMapping mapping = brigadier.mappings().mapping((Class) SoundEffectParser.class);
        assertNotNull(mapping);
        SoundEffectParser<Object> parser = new SoundEffectParser<>();
        ArgumentType<?> argument = (ArgumentType<?>) mapping.mapper().apply(parser);
        assertEquals("minecraft:entity.cat.ambient", argument.parse(new StringReader("minecraft:entity.cat.ambient")).toString());
        SuggestionProvider<?> provider = mapping.makeSuggestionProvider(parser);
        assertNotNull(provider);

        if (CommonBootstrap.evaluateMCVersion(">=", "26.4")) {
            Class<?> serializableArgument = Class.forName("net.minecraft.commands.arguments.SerializableArgument");
            Object nativeArgument = serializableArgument.getMethod("unwrapOrThrow", ArgumentType.class).invoke(null, argument);
            assertEquals("net.minecraft.commands.arguments.IdentifierArgument", nativeArgument.getClass().getName());

            Class<?> customSuggestion = Class.forName("net.minecraft.commands.suggestions.CustomSuggestion");
            Object nativeSuggestion = customSuggestion.getMethod("unwrapOrThrow", SuggestionProvider.class).invoke(null, provider);
            assertEquals("net.minecraft.commands.suggestions.SuggestAvailableSounds", nativeSuggestion.getClass().getName());
        } else {
            Class<?> providers = Class.forName("net.minecraft.commands.synchronization.SuggestionProviders");
            assertSame(providers.getField("AVAILABLE_SOUNDS").get(null), provider);
        }
    }
}

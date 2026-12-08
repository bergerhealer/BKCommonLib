package com.bergerkiller.bukkit.common.internal.logic;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.IdentityHashMap;
import java.util.logging.Level;

import com.bergerkiller.generated.net.minecraft.world.entity.EntityTypeHandle;
import com.bergerkiller.mountiplex.reflection.ClassInterceptor;
import com.bergerkiller.mountiplex.reflection.declarations.TypeDeclaration;
import com.bergerkiller.mountiplex.reflection.util.fast.ConstantReturningInvoker;
import com.bergerkiller.mountiplex.reflection.util.fast.Invoker;
import org.bukkit.entity.Entity;

import com.bergerkiller.bukkit.common.Common;
import com.bergerkiller.bukkit.common.bases.ExtendedEntity;
import com.bergerkiller.bukkit.common.conversion.type.HandleConversion;
import com.bergerkiller.bukkit.common.internal.hooks.EntityTrackerEntryHook;
import com.bergerkiller.bukkit.common.internal.hooks.EntityTrackerEntryHook_1_14;
import com.bergerkiller.bukkit.common.utils.CommonUtil;
import com.bergerkiller.bukkit.common.wrappers.EntityTracker;
import com.bergerkiller.generated.net.minecraft.server.level.EntityTrackerEntryHandle;
import com.bergerkiller.generated.net.minecraft.server.level.EntityTrackerEntryStateHandle;
import com.bergerkiller.generated.net.minecraft.server.level.ServerLevelHandle;
import com.bergerkiller.mountiplex.MountiplexUtil;
import com.bergerkiller.mountiplex.reflection.declarations.Template;
import com.bergerkiller.mountiplex.reflection.resolver.Resolver;
import com.bergerkiller.mountiplex.reflection.util.asm.MPLType;

/**
 * Since Minecraft 1.14 it has become much harder to know what NMS Entity
 * Class is spawned for various Entity Types. This class tracks
 * all these in a map.
 */
class EntityTypingHandler_1_14 extends EntityTypingHandler {
    private final IdentityHashMap<Object, Class<?>> _cache = new IdentityHashMap<Object, Class<?>>();
    /** EntityTypes class holds the static EntityType constants */
    private final Class<?> entityTypesClass;
    private final Handler _handler;
    private Object nmsWorldHandle;

    // Initialize findEntityTypesClass which is a fallback for types we did not pre-register
    public EntityTypingHandler_1_14() {
        this.entityTypesClass = CommonUtil.getClass("net.minecraft.world.entity.EntityTypes");
        this._handler = Template.Class.create(Handler.class, Common.TEMPLATE_RESOLVER);
    }

    @Override
    public void enable() {
        this._handler.forceInitialization();

        // Check
        if (entityTypesClass == null) {
            throw new IllegalStateException("net.minecraft.world.entity.EntityTypes class not found");
        }

        // Initialize a dummy field with the sole purpose of constructing an entity without errors
        {
            // Implement and override ServerLevel. On 26.2+, we got to hook getNextEntityId() to avoid problems
            ClassInterceptor interceptor = new ClassInterceptor() {
                @Override
                protected Invoker<?> getCallback(Method method) {
                    if (method.getName().equals("getNextEntityId")) {
                        return ConstantReturningInvoker.of(1);
                    } else if (method.getName().equals("getSeaLevel")) {
                        return ConstantReturningInvoker.of(64);
                    }
                    return null;
                }
            };
            this.nmsWorldHandle = interceptor.hook(ServerLevelHandle.T.newInstanceNull());

            Object primaryLevelData = this._handler.createPrimaryLevelData();

            this._handler.initWorldServer(this.nmsWorldHandle, primaryLevelData);
        }

        // Pre-register certain classes that cause events to be fired when constructing
        registerEntityTypes("AREA_EFFECT_CLOUD", "net.minecraft.world.entity.AreaEffectCloud");
        registerEntityTypes("ENDER_DRAGON", "net.minecraft.world.entity.boss.enderdragon.EnderDragon");
        registerEntityTypes("FIREBALL", "net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball");
        registerEntityTypes("FISHING_BOBBER", "net.minecraft.world.entity.projectile.FishingHook");
        registerEntityTypes("LIGHTNING_BOLT", "net.minecraft.world.entity.LightningBolt");
        registerEntityTypes("PLAYER", "net.minecraft.server.level.ServerPlayer");
        registerEntityTypes("WITHER", "net.minecraft.world.entity.boss.wither.WitherBoss"); // scoreboard things

        // Go by all static fields in the EntityTypes class and decode the generic type information
        // of the fields to figure out what type is represented. This might fail if generics are stripped
        // during compiling, but most of the time this works fine.
        for (Field f : EntityTypeHandle.T.getType().getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers())) {
                continue;
            }
            TypeDeclaration typeDec = TypeDeclaration.fromType(f.getGenericType());
            if (!EntityTypeHandle.T.getType().isAssignableFrom(typeDec.type)) {
                continue;
            }
            if (typeDec.genericTypes.length != 1) {
                continue;
            }
            Object nmsEntityTypes;
            try {
                if (!Modifier.isPublic(f.getModifiers())) {
                    f.setAccessible(true);
                }
                nmsEntityTypes = f.get(null);
            } catch (Throwable t) {
                continue;
            }

            // If not already registered, register it
            if (!_cache.containsKey(nmsEntityTypes)) {
                _cache.put(nmsEntityTypes, typeDec.genericTypes[0].type);
            }
        }
    }

    @Override
    public void disable() {
    }

    private void registerEntityTypes(String name, String nmsClassName) {
        String realName = Resolver.resolveFieldName(entityTypesClass, name);
        String s = name.equals(realName) ? name : (name + ":" + realName);
        try {
            java.lang.reflect.Field field = MPLType.getDeclaredField(entityTypesClass, realName);
            if ((field.getModifiers() & Modifier.STATIC) == 0) {
                throw new IllegalStateException("EntityType field " + s + " is not static");
            }

            Object nmsEntityTypes;
            if ((field.getModifiers() & Modifier.PUBLIC) == 0) {
                field.setAccessible(true);
                nmsEntityTypes = field.get(null);
                field.setAccessible(false);
            } else {
                nmsEntityTypes = field.get(null);
            }

            Class<?> type = CommonUtil.getClass(nmsClassName);
            if (type == null) {
                throw new IllegalStateException("EntityType type " + nmsClassName + " not found");
            }

            this._cache.put(nmsEntityTypes, type);
        } catch (Throwable t) {
            MountiplexUtil.LOGGER.log(Level.SEVERE, "Failed to find EntityTypes field " + s, t);
        }
    }

    @Override
    public Class<?> getClassFromEntityTypes(Object nmsEntityTypesInstance) {
        Class<?> result = this._cache.get(nmsEntityTypesInstance);
        if (result == null) {
            result = _handler.findClassFromEntityTypes(nmsEntityTypesInstance, this.nmsWorldHandle);
            this._cache.put(nmsEntityTypesInstance, result);
        }
        return result;
    }

    @Override
    public EntityTrackerEntryHandle createEntityTrackerEntry(EntityTracker entityTracker, Entity entity) {
        Object handle = _handler.createEntry(entityTracker.getRawHandle(), HandleConversion.toEntityHandle(entity));
        EntityTrackerEntryHandle entry = EntityTrackerEntryHandle.createHandle(handle);

        // Set the passengers field to the current passengers
        EntityTrackerEntryStateHandle.T.opt_passengers.set(entry.getState().getRaw(), (new ExtendedEntity<Entity>(entity)).getPassengers());

        return entry;
    }

    @Override
    public EntityTrackerEntryHook getEntityTrackerEntryHook(Object entityTrackerEntryHandle) {
        return EntityTrackerEntryHook_1_14.get(entityTrackerEntryHandle, EntityTrackerEntryHook_1_14.class);
    }

    @Override
    public Object hookEntityTrackerEntry(Object entityTrackerEntryHandle) {
        return new EntityTrackerEntryHook_1_14().hook(entityTrackerEntryHandle);
    }

    @Template.Package("net.minecraft.server.level")
    @Template.Import("net.minecraft.world.entity.EntityType")
    @Template.Import("net.minecraft.server.level.ServerLevel")
    @Template.Import("net.minecraft.world.level.LevelSettings")
    @Template.Import("net.minecraft.world.level.storage.PrimaryLevelData")
    @Template.Import("net.minecraft.world.entity.Entity")
    @Template.Import("net.minecraft.world.level.Level")
    @Template.Import("net.minecraft.core.registries.BuiltInRegistries")
    @Template.Import("net.minecraft.core.RegistryAccess")
    @Template.Import("net.minecraft.resources.Identifier")
    @Template.Import("net.minecraft.world.attribute.EnvironmentAttributeSystem")
    @Template.Import("net.minecraft.world.level.dimension.DimensionType")
    @Template.Import("net.minecraft.world.clock.ServerClockManager")
    @Template.Import("net.minecraft.world.entity.UpdateInterval")
    @Template.Import("com.bergerkiller.bukkit.common.utils.CommonUtil")
    @Template.Import("com.bergerkiller.mountiplex.reflection.ClassTemplate")
    @Template.Import("com.bergerkiller.mountiplex.reflection.util.NullInstantiator")
    public static abstract class Handler extends Template.Class<Template.Handle> {

        /*
         * <CLASS_FROM_ENTITYTYPES>
         * public static Class<?> findClassFromEntityTypes((Object) EntityType entityTypes, (Object) Level world) {
         *     Object entity;
         *     try {
         * #if version >= 1.21.2
         *         entity = entityTypes.create(world, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
         * #elseif version >= 1.18
         *         entity = entityTypes.create(world);
         * #else
         *         entity = entityTypes.a(world);
         * #endif
         *     } catch (Throwable t) {
         *         // Try to find some descriptive name for this entity type
         *         // This could fail if the type is not registered
         *         Identifier name = (Identifier) BuiltInRegistries.ENTITY_TYPE.getKey(entityTypes);
         *         if (name == null) {
         *             throw new IllegalStateException("Failed to find entity class of unregistered entity type (" +
         *                     entityTypes.getClass().getName() + ")", t);
         *         }
         *
         *         // Look the same entity type object up again by this same key
         *         // If this returns a different object, try with that instead
         * #if version >= 26.2
         *         EntityType entityTypesAlter = (EntityType) BuiltInRegistries.ENTITY_TYPE.getValue(name);
         * #else
         *         EntityType entityTypesAlter = (EntityType) BuiltInRegistries.ENTITY_TYPE.get(name);
         * #endif
         *         if (entityTypes == entityTypesAlter || entityTypesAlter == null) {
         *             throw new IllegalStateException("Failed to construct entity of type " + name, t);
         *         }
         *
         *         // Try again, but this time with the one from the registry
         *         try {
         * #if version >= 1.21.2
         *             entity = entityTypesAlter.create(world, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
         * #elseif version >= 1.18
         *             entity = entityTypesAlter.create(world);
         * #else
         *             entity = entityTypesAlter.a(world);
         * #endif
         *         } catch (Throwable t2) {
         *             // Throw the original error
         *             throw new IllegalStateException("Failed to construct entity of (adjusted) type " + name, t);
         *         }
         *     }
         *
         *     if (entity == null) {
         *         return null;
         *     } else {
         *         return entity.getClass();
         *     }
         * }
         */
        @Template.Generated("%CLASS_FROM_ENTITYTYPES%")
        public abstract Class<?> findClassFromEntityTypes(Object entityTypes, Object world);

        /*
         * <CREATE_PRIMARY_LEVEL_DATA>
         * public static Object createPrimaryLevelData() {
         *     // Create WorldData instance by null-constructing it
         *     PrimaryLevelData primaryLevelData;
         *     Class worldDataServerType = CommonUtil.getClass("net.minecraft.world.level.storage.PrimaryLevelData");
         * #if version >= 1.16
         *     primaryLevelData = (PrimaryLevelData) NullInstantiator.of(worldDataServerType).create();
         * #else
         *     primaryLevelData = (PrimaryLevelData) ClassTemplate.create(worldDataServerType)
         *             .getConstructor(new Class[0])
         *             .newInstance(new Object[0]);
         * #endif
         *
         *     // Also assign the LevelSettings, required on 26.2+
         * #if version >= 26.1
         *     net.minecraft.world.level.LevelSettings$DifficultySettings difficultySettings = new net.minecraft.world.level.LevelSettings$DifficultySettings(
         *             net.minecraft.world.Difficulty.NORMAL, false, false);
         *     LevelSettings levelSettings = new LevelSettings(
         *             "zzdummyzz", // levelName
         *             net.minecraft.world.level.GameType.SURVIVAL,
         *             difficultySettings,
         *             false, // allowCommands
         *             net.minecraft.world.level.WorldDataConfiguration.DEFAULT
         *     );
         *     #require PrimaryLevelData public LevelSettings settings;
         *     primaryLevelData#settings = levelSettings;
         * #endif
         *     return primaryLevelData;
         * }
         */
        @Template.Generated("%CREATE_PRIMARY_LEVEL_DATA%")
        public abstract Object createPrimaryLevelData();

        /*
         * <INIT_WORLD>
         * public static void initWorldServer((Object) ServerLevel worldserver, (Object) PrimaryLevelData worldData) {
         *     String dummyWorldName = "zzdummyzz";
         *
         *     // Ensure dimensionTypeRegistration is initialized, environment attributes init needs this
         * #if version >= 1.21.11
         *     net.minecraft.server.MinecraftServer minecraftServer = net.minecraft.server.MinecraftServer.getServer();
         *     net.minecraft.core.RegistryAccess$Frozen registry = minecraftServer.getServer().registryAccess();
         *     net.minecraft.core.Registry dimensionRegistry = registry.lookupOrThrow(net.minecraft.core.registries.Registries.DIMENSION_TYPE);
         *     DimensionType dimensionType = (DimensionType) dimensionRegistry.getValue(net.minecraft.world.level.dimension.BuiltinDimensionTypes.OVERWORLD);
         *     net.minecraft.core.Holder dimensionTypeHolder = dimensionRegistry.wrapAsHolder(dimensionType);
         *     if (dimensionType == null || dimensionTypeHolder == null) {
         *         throw new IllegalStateException("Overworld dimension type not found");
         *     }
         *     if (dimensionTypeHolder.value() == null) {
         *         throw new IllegalStateException("DimensionType wrapasholder returned a holder with a null value");
         *     }
         *     #require net.minecraft.world.level.Level  private final net.minecraft.core.Holder<net.minecraft.world.level.dimension.DimensionType> dimensionTypeRegistration;
         *     worldserver#dimensionTypeRegistration = dimensionTypeHolder;
         *
         *     // Universe Spigot
         *   #if exists net.minecraft.world.level.Level private net.minecraft.world.level.dimension.DimensionType cachedDimensionType
         *     #require net.minecraft.world.level.Level private net.minecraft.world.level.dimension.DimensionType cachedDimensionType;
         *     worldserver#cachedDimensionType = dimensionType;
         *   #endif
         *
         *     // Assign MinecraftServer instance to the world server. Needed on 26.1.1 at least.
         *     #require ServerLevel private final net.minecraft.server.MinecraftServer server;
         *     worldserver#server = minecraftServer;
         * #endif
         *
         *     // Ensure registryAccess is initialized, some entities call this in the constructor to lookup stuff
         * #if version >= 1.21.6
         *     RegistryAccess registryAccess = org.bukkit.craftbukkit.CraftRegistry.getMinecraftRegistry();
         *     #require net.minecraft.world.level.Level private final net.minecraft.core.RegistryAccess registryAccess;
         *     worldserver#registryAccess = registryAccess;
         * #endif
         *
         *     // Ensure ServerClockManager is initialized, EnvironmentAttributeSystem depends on this
         * #if version >= 26.2
         *     ServerClockManager serverClockManager = (ServerClockManager) ServerClockManager.TYPE.constructor().get();
         *   #if paper
         *     serverClockManager.init(minecraftServer, worldserver);
         *   #else
         *     serverClockManager.init(worldserver);
         *   #endif
         *     #require ServerLevel private final ServerClockManager clockManager;
         *     worldserver#clockManager = serverClockManager;
         * #endif
         *
         *     // Ensure EnvironmentAttributes is initialized, entities use it in their 'Brain' AI logic
         * #if version >= 1.21.11
         *     EnvironmentAttributeSystem environmentAttributes = EnvironmentAttributeSystem.builder().addDefaultLayers(worldserver).build();
         *     #require ServerLevel private EnvironmentAttributeSystem environmentAttributes;
         *     worldserver#environmentAttributes = environmentAttributes;
         * #endif
         *
         *     // Spigot World configuration
         * #if fieldexists net.minecraft.world.level.Level public final org.spigotmc.SpigotWorldConfig spigotConfig;
         *     org.spigotmc.SpigotWorldConfig spigotConfig;
         * 
         *     // While loading set verbose to false, and later restore, to avoid logging a bunch of crap about this dummy world
         *     String spigotDummyWorldConfigKey = "world-settings." + dummyWorldName;
         *     String spigotConfigVerboseKey = spigotDummyWorldConfigKey + ".verbose";
         *     boolean hadDummyWorldConfig = org.spigotmc.SpigotConfig.config.contains(spigotDummyWorldConfigKey);
         *     boolean hadVerboseConfigOption = org.spigotmc.SpigotConfig.config.contains(spigotConfigVerboseKey, true);
         *     boolean prevVerboseConfigOption = org.spigotmc.SpigotConfig.config.getBoolean(spigotConfigVerboseKey, true);
         *     org.spigotmc.SpigotConfig.config.set(spigotConfigVerboseKey, Boolean.FALSE);
         *     try {
         *         #require net.minecraft.world.level.Level public final org.spigotmc.SpigotWorldConfig spigotConfig;
         *   #if exists org.spigotmc.SpigotWorldConfig public SpigotWorldConfig(String legacyWorldName, net.kyori.adventure.key.Key key);
         *         spigotConfig = new org.spigotmc.SpigotWorldConfig(dummyWorldName, net.kyori.adventure.key.Key.key(dummyWorldName));
         *   #else
         *         spigotConfig = new org.spigotmc.SpigotWorldConfig(dummyWorldName);
         *   #endif
         *         worldserver#spigotConfig = spigotConfig;
         *     } finally {
         *         // Restore
         *         if (hadVerboseConfigOption) {
         *             org.spigotmc.SpigotConfig.config.set(spigotConfigVerboseKey, Boolean.valueOf(prevVerboseConfigOption));
         *         } else {
         *             org.spigotmc.SpigotConfig.config.set(spigotConfigVerboseKey, null);
         *         }
         *         // This will almost always be the case, unless some idiot named his world exactly like that...
         *         // Don't underestimate stupidity! So check for that 1/1000000 chance.
         *         if (!hadDummyWorldConfig) {
         *             org.spigotmc.SpigotConfig.config.set(spigotDummyWorldConfigKey, null);
         *         }
         *     }
         * #endif
         * 
         * // Paper(Spigot) World configuration
         * #if fieldexists net.minecraft.world.level.Level private final io.papermc.paper.configuration.WorldConfiguration paperConfig;
         *     #require net.minecraft.world.level.Level private final io.papermc.paper.configuration.WorldConfiguration paperConfig;
         *   #if version >= 1.21
         *     net.minecraft.resources.Identifier worldKey = net.minecraft.resources.Identifier.parse(dummyWorldName);
         *   #else
         *     net.minecraft.resources.Identifier worldKey = new net.minecraft.resources.Identifier(dummyWorldName);
         *   #endif
         *   #if exists io.papermc.paper.configuration.WorldConfiguration io.papermc.paper.configuration.WorldConfiguration(net.minecraft.resources.Identifier worldKey);
         *     #require io.papermc.paper.configuration.WorldConfiguration io.papermc.paper.configuration.WorldConfiguration create_paper_wc:<init>(net.minecraft.resources.Identifier worldKey);
         *     io.papermc.paper.configuration.WorldConfiguration paperWorldConfig = #create_paper_wc(worldKey);
         *   #else
         *     #require io.papermc.paper.configuration.WorldConfiguration io.papermc.paper.configuration.WorldConfiguration create_paper_wc:<init>(org.spigotmc.SpigotWorldConfig spigotWC, net.minecraft.resources.Identifier worldKey);
         *     io.papermc.paper.configuration.WorldConfiguration paperWorldConfig = #create_paper_wc(spigotConfig, worldKey);
         *   #endif
         *     com.bergerkiller.bukkit.common.internal.logic.EntityTypingHandler.initConfigurationPartRecurse(paperWorldConfig);
         *
         *     worldserver#paperConfig = paperWorldConfig;
         * #elseif fieldexists net.minecraft.world.level.Level public final com.destroystokyo.paper.PaperWorldConfig paperConfig;
         *     #require net.minecraft.world.level.Level public final com.destroystokyo.paper.PaperWorldConfig paperConfig;
         *     com.destroystokyo.paper.PaperWorldConfig paperConfig = new com.destroystokyo.paper.PaperWorldConfig(dummyWorldName, spigotConfig);
         *     worldserver#paperConfig = paperConfig;
         * #elseif fieldexists net.minecraft.world.level.Level public final com.destroystokyo.paper.PaperWorldConfig paperSpigotConfig;
         *     #require net.minecraft.world.level.Level public final com.destroystokyo.paper.PaperWorldConfig paperSpigotConfig;
         *     com.destroystokyo.paper.PaperWorldConfig paperConfig = new com.destroystokyo.paper.PaperWorldConfig(dummyWorldName, spigotConfig);
         *     worldserver#paperSpigotConfig = paperConfig;
         * #endif
         * 
         * // Purpur World configuration
         * #if fieldexists net.minecraft.world.level.Level public final org.purpurmc.purpur.PurpurWorldConfig purpurConfig;
         *     #require net.minecraft.world.level.Level public final org.purpurmc.purpur.PurpurWorldConfig purpurConfig;
         *     org.purpurmc.purpur.PurpurWorldConfig purpurConfig;
         *   #if exists org.purpurmc.purpur.PurpurWorldConfig public PurpurWorldConfig(String legacyWorldName, org.bukkit.World.Environment environment, net.kyori.adventure.key.Key worldKey);
         *     purpurConfig = new org.purpurmc.purpur.PurpurWorldConfig(dummyWorldName, org.bukkit.World$Environment.NORMAL, net.kyori.adventure.key.Key.key(dummyWorldName));
         *   #elseif exists org.purpurmc.purpur.PurpurWorldConfig public PurpurWorldConfig(net.minecraft.server.level.ServerLevel level, String worldName, org.bukkit.World.Environment environment);
         *     purpurConfig = new org.purpurmc.purpur.PurpurWorldConfig(worldserver, dummyWorldName, org.bukkit.World$Environment.NORMAL);
         *   #elseif exists org.purpurmc.purpur.PurpurWorldConfig public PurpurWorldConfig(String worldName, org.bukkit.World.Environment environment);
         *     purpurConfig = new org.purpurmc.purpur.PurpurWorldConfig(dummyWorldName, org.bukkit.World$Environment.NORMAL);
         *   #elseif exists org.purpurmc.purpur.PurpurWorldConfig public org.purpurmc.purpur.PurpurWorldConfig(String worldName);
         *     purpurConfig = new org.purpurmc.purpur.PurpurWorldConfig(dummyWorldName);
         *   #else
         *     purpurConfig = new org.purpurmc.purpur.PurpurWorldConfig(dummyWorldName, paperConfig, spigotConfig);
         *   #endif
         *     worldserver#purpurConfig = purpurConfig;
         * #endif
         * 
         * #if version >= 1.17
         *     // WritableLevelData field
         *     #require net.minecraft.world.level.Level protected final net.minecraft.world.level.storage.WritableLevelData levelData;
         *     worldserver#levelData = worldData;
         * 
         *     // PrimaryLevelData field (on some servers, it uses the WritableLevelData field instead)
         *   #if exists net.minecraft.server.level.ServerLevel public final net.minecraft.world.level.storage.PrimaryLevelData serverLevelData;
         *     #require net.minecraft.server.level.ServerLevel public final net.minecraft.world.level.storage.PrimaryLevelData serverLevelData;
         *     worldserver#serverLevelData = worldData;
         *   #endif
         * #elseif version >= 1.16
         *     // WritableLevelData field
         *     #require net.minecraft.world.level.Level public final net.minecraft.world.level.storage.WritableLevelData worldData;
         *     worldserver#worldData = worldData;
         * 
         *     // PrimaryLevelData field (on some servers, it uses the WritableLevelData field instead)
         *   #if exists net.minecraft.server.level.ServerLevel public final net.minecraft.world.level.storage.PrimaryLevelData worldDataServer;
         *     #require net.minecraft.server.level.ServerLevel public final net.minecraft.world.level.storage.PrimaryLevelData worldDataServer;
         *     worldserver#worldDataServer = worldData;
         *   #endif
         * #else
         *     // worldProvider field
         *     int envId = org.bukkit.World.Environment.NORMAL.getId();
         *     worldserver.worldProvider = net.minecraft.world.level.dimension.DimensionType.a(envId).getWorldProvider((Level) worldserver);
         * 
         *     // worldData field
         *     #require net.minecraft.world.level.Level public final net.minecraft.world.level.storage.LevelData worldData;
         *     worldserver#worldData = worldData;
         * #endif
         * 
         *     // Random field
         * #if version >= 1.19
         *   #if version >= 26.1
         *     #require net.minecraft.world.level.Level protected final net.minecraft.util.RandomSource random;
         *   #else
         *     #require net.minecraft.world.level.Level public final net.minecraft.util.RandomSource random;
         *   #endif
         *     net.minecraft.util.RandomSource newRandom = net.minecraft.util.RandomSource.create();
         *     worldserver#random = newRandom;
         * #else
         *     #require net.minecraft.world.level.Level public final java.util.Random random;
         *     java.util.Random newRandom = new java.util.Random();
         *     worldserver#random = newRandom;
         * #endif
         *
         * #if exists net.minecraft.server.level.ServerLevel public final org.dreeam.leaf.async.tracker.AsyncTracker leaf$asyncTracker;
         *     // Leaf server has an AsyncTracker leaf$asyncTracker in the world that entity constructors try activating
         *     // We give it an instance, but it is not used in practice thankfully
         *     #require net.minecraft.server.level.ServerLevel public final org.dreeam.leaf.async.tracker.AsyncTracker leaf_tracker:leaf$asyncTracker;
         *     org.dreeam.leaf.async.tracker.AsyncTracker leaf_tracker = new org.dreeam.leaf.async.tracker.AsyncTracker();
         *     worldserver#leaf_tracker = leaf_tracker;
         * #endif
         *
         *     // server field (for enabledFeatures() call on 1.19.3+)
         *     #require net.minecraft.server.level.ServerLevel private final net.minecraft.server.MinecraftServer server;
         *     worldserver#server = net.minecraft.server.MinecraftServer.getServer();
         * }
         */
        @Template.Generated("%INIT_WORLD%")
        public abstract void initWorldServer(Object world, Object worldData);

        /*
         * <CREATE_ENTRY>
         * public static Object createEntry((Object) ChunkMap playerChunkMap, (Object) Entity entity) {
         * #if version >= 1.18
         *     EntityType entitytypes = entity.getType();
         *     int range = entitytypes.clientTrackingRange() * 16;
         * #else
         *     EntityType entitytypes = entity.getEntityType();
         *     int range = entitytypes.getChunkRange() * 16;
         * #endif
         *
         * #if exists org.spigotmc.TrackingRange
         *     range = org.spigotmc.TrackingRange.getEntityTrackingRange(entity, range);
         * #endif
         *
         * #if version >= 26.3
         *     UpdateInterval updateInterval = entitytypes.hasUpdateInterval() ? UpdateInterval.periodic(entitytypes.updateInterval()) : UpdateInterval.NEVER;
         *     boolean trackDeltas = entitytypes.trackDeltas();
         * #elseif version >= 1.18
         *     int updateInterval = entitytypes.updateInterval();
         *     boolean trackDeltas = entitytypes.trackDeltas();
         * #else
         *     int updateInterval = entitytypes.getUpdateInterval();
         *     boolean trackDeltas = entitytypes.isDeltaTracking();
         * #endif
         * 
         *     return new ChunkMap$TrackedEntity(playerChunkMap, entity, range, updateInterval, trackDeltas);
         * }
         */
        @Template.Generated("%CREATE_ENTRY%")
        public abstract Object createEntry(Object playerChunkMap, Object entity);
    }
}

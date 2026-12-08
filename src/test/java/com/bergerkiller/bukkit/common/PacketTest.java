package com.bergerkiller.bukkit.common;

import static org.junit.Assert.*;

import com.bergerkiller.bukkit.common.internal.CommonBootstrap;
import com.bergerkiller.bukkit.common.internal.CommonCapabilities;
import com.bergerkiller.bukkit.common.wrappers.ChatText;
import com.bergerkiller.generated.net.minecraft.network.protocol.game.ClientboundSetPassengersPacketHandle;
import com.bergerkiller.generated.net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacketHandle;
import com.bergerkiller.generated.net.minecraft.network.protocol.game.ClientboundAddEntityPacketHandle;
import com.bergerkiller.generated.net.minecraft.network.protocol.game.ClientboundAddMobPacketHandle;
import com.bergerkiller.generated.net.minecraft.network.protocol.game.ClientboundAddPlayerPacketHandle;
import com.bergerkiller.generated.net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacketHandle;
import com.bergerkiller.generated.net.minecraft.network.protocol.game.ClientboundMoveEntityPacketHandle;
import org.junit.Test;

import com.bergerkiller.bukkit.common.bases.IntVector3;
import com.bergerkiller.bukkit.common.nbt.CommonTagCompound;
import com.bergerkiller.bukkit.common.protocol.PacketType;
import com.bergerkiller.bukkit.common.resources.BlockStateType;
import com.bergerkiller.generated.net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacketHandle;

public class PacketTest {

    @Test
    public void testSteppedMovementStartImmediately() {
        if (!CommonBootstrap.evaluateMCVersion(">=", "26.4")) {
            return;
        }
        ClientboundEntityPositionSyncPacketHandle.SteppedPosition position =
                new ClientboundEntityPositionSyncPacketHandle.SteppedPosition();
        assertSame(position, position.startImmediately());
        assertTrue(position.startImmediately);
        assertSame(position, position.startImmediately(false));
        assertFalse(position.startImmediately);
        assertSame(position, position.startImmediately(true));
        position.addStep(1.0, 2.0, 3.0, 2);
        ClientboundEntityPositionSyncPacketHandle sync =
                ClientboundEntityPositionSyncPacketHandle.createNew(42, position, 10.0f, 20.0f, true);
        ClientboundEntityPositionSyncPacketHandle.SteppedPosition decodedPosition =
                (ClientboundEntityPositionSyncPacketHandle.SteppedPosition) sync.getPosition();
        assertTrue(decodedPosition.startImmediately);
        assertEquals(2, decodedPosition.getTicks());
        assertEquals(3.0, decodedPosition.getZ(), 0.0);
        sync = ClientboundEntityPositionSyncPacketHandle.createNew(42, position.startImmediately(false), 10.0f, 20.0f, true);
        assertFalse(((ClientboundEntityPositionSyncPacketHandle.SteppedPosition) sync.getPosition()).startImmediately);

        ClientboundMoveEntityPacketHandle.SteppedPositionChange change =
                new ClientboundMoveEntityPacketHandle.SteppedPositionChange();
        assertSame(change, change.startImmediately());
        assertTrue(change.startImmediately);
        assertSame(change, change.startImmediately(false));
        assertFalse(change.startImmediately);
        assertSame(change, change.startImmediately(true));
        change.addStep(0.25, 0.5, 0.75, 3);
        ClientboundMoveEntityPacketHandle.PosHandle move =
                ClientboundMoveEntityPacketHandle.PosHandle.createNew(42, change, true);
        ClientboundMoveEntityPacketHandle.SteppedPositionChange decodedChange =
                (ClientboundMoveEntityPacketHandle.SteppedPositionChange) move.getPositionChange();
        assertTrue(decodedChange.startImmediately);
        assertEquals(3, decodedChange.getTicks());
        assertEquals(0.75, decodedChange.getDeltaZ(), 0.0);
        move.setPositionChange(change.startImmediately(false));
        assertFalse(((ClientboundMoveEntityPacketHandle.SteppedPositionChange) move.getPositionChange()).startImmediately);
    }

    @Test
    public void testInitialMovementVector() {
        ClientboundAddEntityPacketHandle packet = ClientboundAddEntityPacketHandle.createNew();
        assertEquals(new org.bukkit.util.Vector(), packet.getMotVector());
        packet.setMotY(0.2);
        assertEquals(new org.bukkit.util.Vector(0.0, 0.2, 0.0), packet.getMotVector());
    }

    @Test
    public void testPlayerSpawnPacketDefaults() {
        CommonBootstrap.initServer();
        ClientboundAddPlayerPacketHandle player = ClientboundAddPlayerPacketHandle.createNew();
        assertEquals(0, player.getEntityId());
        if (CommonBootstrap.evaluateMCVersion(">=", "26.4")) {
            assertEquals(new java.util.UUID(0L, 0L), player.getEntityUUID());
        }
        player.setEntityId(42);
        player.setPosX(12.5);
        assertEquals(42, player.getEntityId());
        assertEquals(12.5, player.getPosX(), 0.0);
        if (CommonBootstrap.evaluateMCVersion(">=", "1.20.2")) {
            ClientboundAddEntityPacketHandle entity = ClientboundAddEntityPacketHandle.createHandle(player.getRaw());
            assertEquals(org.bukkit.entity.EntityType.PLAYER, entity.getEntityType());
            assertEquals(new org.bukkit.util.Vector(), entity.getMotVector());
        }
    }

    @Test
    public void testLegacySpawnPacketInitialMovementVector() {
        ClientboundAddEntityPacketHandle entity = ClientboundAddEntityPacketHandle.createHandle(
                PacketType.OUT_ENTITY_SPAWN.newInstance().getHandle());
        assertEquals(new org.bukkit.util.Vector(), entity.getMotVector());
        entity.setMotY(0.2);
        assertEquals(new org.bukkit.util.Vector(0.0, 0.2, 0.0), entity.getMotVector());

        ClientboundAddMobPacketHandle mob = ClientboundAddMobPacketHandle.createHandle(
                PacketType.OUT_ENTITY_SPAWN_LIVING.newInstance().getHandle());
        assertEquals(new org.bukkit.util.Vector(), mob.getMotVector());
        mob.setMotY(0.2);
        assertEquals(new org.bukkit.util.Vector(0.0, 0.2, 0.0), mob.getMotVector());
    }

    @Test
    public void testBundleOutgoing() {
        if (!CommonCapabilities.HAS_BUNDLE_PACKET) {
            return;
        }

        CommonBootstrap.initServer();
        assertNotNull(PacketType.OUT_BUNDLE.getType());
        assertTrue(PacketType.OUT_BUNDLE.isOutGoing());
    }

    @Test
    public void testBlockStateType() {
        assertEquals(9, BlockStateType.SIGN.getSerializedId());
        assertEquals("minecraft:sign", BlockStateType.SIGN.getKey().toString());
    }

    @Test
    public void testBlockStateChangePacket() {
        CommonTagCompound metadata = new CommonTagCompound();
        metadata.putValue("Text1", "a");
        metadata.putValue("Text2", "b");
        metadata.putValue("Text3", "c");
        metadata.putValue("Text4", "d");
        ClientboundBlockEntityDataPacketHandle packet = ClientboundBlockEntityDataPacketHandle.createNew(
                IntVector3.of(1, 2, 3), BlockStateType.SIGN, metadata.clone());
        assertEquals(IntVector3.of(1, 2, 3), packet.getPosition());
        assertEquals(BlockStateType.SIGN, packet.getType());
        assertEquals(metadata, packet.getData());
    }

    @Test
    public void testPacketDirection() {
        CommonBootstrap.initServer();
        assertFalse(PacketType.IN_CHAT.isOutGoing());
        assertFalse(PacketType.IN_STEER_VEHICLE.isOutGoing());
        assertFalse(PacketType.IN_POSITION_LOOK.isOutGoing());
        assertFalse(PacketType.IN_PUNCH.isOutGoing());
        assertTrue(PacketType.OUT_BLOCK_CHANGE.isOutGoing());
        assertTrue(PacketType.OUT_ENTITY_MOVE.isOutGoing());
        assertTrue(PacketType.OUT_MAP.isOutGoing());
        assertTrue(PacketType.OUT_MAP_CHUNK.isOutGoing());
    }

    @Test
    public void testPacketEntityLivingCreateNew() {
        assertNotNull(ClientboundAddMobPacketHandle.createNew());
        assertNotNull(PacketType.OUT_ENTITY_SPAWN_LIVING.newInstance());
    }

    @Test
    public void testPacketMountCreateNew() {
        // Mount packet is unavailable before 1.9
        if (CommonBootstrap.evaluateMCVersion("<", "1.9")) {
            return;
        }

        assertNotNull(ClientboundSetPassengersPacketHandle.createNew());
        assertNotNull(PacketType.OUT_MOUNT.newInstance());
    }

    @Test
    public void testPacketScoreboardTeamParameters() {
        ClientboundSetPlayerTeamPacketHandle packet = ClientboundSetPlayerTeamPacketHandle.createNew();
        assertNotNull(packet);
        packet.setDisplayName(ChatText.fromMessage("Dummy"));
        assertEquals(ChatText.fromMessage("Dummy"), packet.getDisplayName());
    }

    @Test
    public void testPacketScoreboardTeamVisibility() {
        ClientboundSetPlayerTeamPacketHandle packet = ClientboundSetPlayerTeamPacketHandle.createNew();
        assertNotNull(packet);

        packet.setVisibility("never");
        assertEquals("never", packet.getVisibility());

        packet.setVisibility("always");
        assertEquals("always", packet.getVisibility());
    }

    @Test
    public void testPacketScoreboardTeamCollisionRule() {
        ClientboundSetPlayerTeamPacketHandle packet = ClientboundSetPlayerTeamPacketHandle.createNew();
        assertNotNull(packet);

        // Collision rule is since 1.9. After, we do expect a stable no-op API
        if (CommonBootstrap.evaluateMCVersion(">=", "1.9")) {
            packet.setCollisionRule("pushOtherTeams");
            assertEquals("pushOtherTeams", packet.getCollisionRule());

            packet.setCollisionRule("never");
            assertEquals("never", packet.getCollisionRule());
        } else {
            packet.setCollisionRule("pushOtherTeams");
            assertEquals("always", packet.getCollisionRule());

            packet.setCollisionRule("never");
            assertEquals("always", packet.getCollisionRule());
        }
    }
}

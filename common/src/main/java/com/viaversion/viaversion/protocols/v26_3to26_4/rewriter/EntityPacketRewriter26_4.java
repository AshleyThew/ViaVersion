/*
 * This file is part of ViaVersion - https://github.com/ViaVersion/ViaVersion
 * Copyright (C) 2016-2026 ViaVersion and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package com.viaversion.viaversion.protocols.v26_3to26_4.rewriter;

import com.viaversion.viaversion.api.data.FullMappings;
import com.viaversion.viaversion.api.data.entity.TrackedEntity;
import com.viaversion.viaversion.api.minecraft.entities.EntityType;
import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_4;
import com.viaversion.viaversion.api.minecraft.entitydata.types.EntityDataTypes26_3;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.minecraft.item.ItemBase;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPacket26_3;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ServerboundPackets26_3;
import com.viaversion.viaversion.protocols.v26_3to26_4.Protocol26_3To26_4;
import com.viaversion.viaversion.protocols.v26_3to26_4.storage.HeadYawStorage;
import com.viaversion.viaversion.protocols.v26_3to26_4.storage.ProtocolStorables26_4;
import com.viaversion.viaversion.rewriter.EntityRewriter;
import java.util.Arrays;
import org.checkerframework.checker.nullness.qual.Nullable;

public final class EntityPacketRewriter26_4 extends EntityRewriter<ClientboundPacket26_3, Protocol26_3To26_4> {

    private static final int ENTITY_PATHS_SUBSCRIPTION_ID = 5;
    private static final int RELEASE_USE_ITEM_ACTION = 6;
    private static final int CANCEL_USE_ITEM_ACTION = 7;
    private static final int SWAP_ITEM_WITH_OFFHAND_ACTION = 8;
    private static final int OFF_HAND_SLOT = 9;

    public EntityPacketRewriter26_4(final Protocol26_3To26_4 protocol) {
        super(protocol);
    }

    @Override
    public void registerPackets() {
        protocol.appendClientbound(ClientboundPackets26_3.RESPAWN, wrapper -> {
            wrapper.resetReader();

            wrapper.passthrough(Types.VAR_INT); // Dimension
            wrapper.passthrough(Types.STRING); // World

            storeBiomeZoomSeed(wrapper);
            wrapper.passthrough(Types.VAR_INT); // Gamemode
            wrapper.passthrough(Types.OPTIONAL_VAR_INT); // Previous gamemode
            wrapper.read(Types.BOOLEAN); // Debug
        });
        protocol.appendClientbound(ClientboundPackets26_3.LOGIN, wrapper -> {
            wrapper.resetReader();

            wrapper.passthrough(Types.INT); // Entity ID
            wrapper.passthrough(Types.BOOLEAN); // Hardcore
            wrapper.passthrough(Types.STRING_ARRAY); // World List
            wrapper.passthrough(Types.VAR_INT); // Max players
            wrapper.passthrough(Types.VAR_INT); // View distance
            wrapper.passthrough(Types.VAR_INT); // Simulation distance
            wrapper.passthrough(Types.BOOLEAN); // Reduced debug info
            wrapper.passthrough(Types.BOOLEAN); // Show death screen
            wrapper.passthrough(Types.BOOLEAN); // Limited crafting

            wrapper.passthrough(Types.VAR_INT);
            wrapper.passthrough(Types.STRING);

            storeBiomeZoomSeed(wrapper);
            wrapper.passthrough(Types.VAR_INT); // Gamemode
            wrapper.passthrough(Types.OPTIONAL_VAR_INT); // Previous gamemode
            wrapper.read(Types.BOOLEAN); // Debug
        });

        protocol.registerServerbound(ServerboundPackets26_3.PLAYER_ACTION, wrapper -> {
            final int action = wrapper.read(Types.VAR_INT);
            final ProtocolStorables26_4 storables = wrapper.user().storables(protocol);
            if (action != CANCEL_USE_ITEM_ACTION) {
                if (action == SWAP_ITEM_WITH_OFFHAND_ACTION) {
                    final boolean[] items = storables.releaseSafeItems();
                    final boolean held = items[storables.selectedSlot()];
                    items[storables.selectedSlot()] = items[OFF_HAND_SLOT];
                    items[OFF_HAND_SLOT] = held;
                }
                wrapper.write(Types.VAR_INT, action > CANCEL_USE_ITEM_ACTION ? action - 1 : action);
                return;
            }

            // Releasing only stops using the item, except for bows, crossbows and tridents
            if (storables.releaseSafeItems()[storables.usedSlot()]) {
                wrapper.write(Types.VAR_INT, RELEASE_USE_ITEM_ACTION);
                return;
            }

            // 1.16+ servers stop using the item in the main hand when the selected slot changes
            if (storables.usedSlot() == OFF_HAND_SLOT || wrapper.user().getProtocolInfo().serverProtocolVersion().olderThan(ProtocolVersion.v1_16)) {
                wrapper.cancel();
                return;
            }

            final int slot = storables.selectedSlot();
            final PacketWrapper selectOther = wrapper.create(ServerboundPackets26_3.SET_CARRIED_ITEM);
            selectOther.write(Types.SHORT, (short) ((slot + 1) % 9));
            selectOther.sendToServer(Protocol26_3To26_4.class);

            wrapper.clearPacket();
            wrapper.setPacketType(ServerboundPackets26_3.SET_CARRIED_ITEM);
            wrapper.write(Types.SHORT, (short) slot);
        });
        protocol.appendServerbound(ServerboundPackets26_3.USE_ITEM, wrapper -> {
            final ProtocolStorables26_4 storables = wrapper.user().storables(protocol);
            storables.setUsedSlot(wrapper.passthrough(Types.VAR_INT) == 1 ? OFF_HAND_SLOT : storables.selectedSlot());
        });
        protocol.appendServerbound(ServerboundPackets26_3.SET_CARRIED_ITEM, wrapper -> {
            final ProtocolStorables26_4 storables = wrapper.user().storables(protocol);
            storables.setSelectedSlot(wrapper.passthrough(Types.SHORT));
        });
        protocol.appendClientbound(ClientboundPackets26_3.SET_HELD_SLOT, wrapper -> {
            final ProtocolStorables26_4 storables = wrapper.user().storables(protocol);
            storables.setSelectedSlot(wrapper.passthrough(Types.VAR_INT));
        });

        protocol.appendClientbound(ClientboundPackets26_3.CONTAINER_SET_CONTENT, wrapper -> {
            final int containerId = wrapper.get(Types.VAR_INT, 0);
            final Item[] items = wrapper.get(protocol.mappedTypes().itemArray(), 0);
            if (containerId != 0) {
                final ProtocolStorables26_4 storables = wrapper.user().storables(protocol);
                storables.setContainer(containerId, items.length);
            }
            for (int i = 0; i < items.length; i++) {
                trackItem(wrapper, containerId, i, items[i], true);
            }
        });
        protocol.appendClientbound(ClientboundPackets26_3.CONTAINER_SET_SLOT, wrapper -> {
            final int containerId = wrapper.get(Types.VAR_INT, 0);
            if (containerId != -1) {
                trackItem(wrapper, containerId, wrapper.get(Types.SHORT, 0), wrapper.get(protocol.mappedTypes().item(), 0), true);
            }
        });
        protocol.appendClientbound(ClientboundPackets26_3.SET_PLAYER_INVENTORY, wrapper -> {
            final int slot = wrapper.get(Types.VAR_INT, 0);
            trackItem(wrapper, 0, slot == 40 ? 45 : slot < 9 ? slot + 36 : -1, wrapper.get(protocol.mappedTypes().item(), 0), true);
        });
        protocol.appendServerbound(ServerboundPackets26_3.CONTAINER_CLICK, wrapper -> {
            final int containerId = wrapper.get(Types.VAR_INT, 0);
            final int changedSlots = wrapper.get(Types.VAR_INT, 3);
            for (int i = 0; i < changedSlots; i++) {
                trackItem(wrapper, containerId, wrapper.get(Types.SHORT, i + 1), wrapper.get(Types.HASHED_ITEM, i), false);
            }
        });
        protocol.appendServerbound(ServerboundPackets26_3.SET_CREATIVE_MODE_SLOT, wrapper -> {
            if (!wrapper.isCancelled()) {
                trackItem(wrapper, 0, wrapper.get(Types.SHORT, 0), wrapper.get(protocol.types().lengthPrefixedItem(), 0), false);
            }
        });

        protocol.registerClientbound(ClientboundPackets26_3.MOVE_ENTITY_POS, this::handleVecDelta);
        protocol.registerClientbound(ClientboundPackets26_3.MOVE_ENTITY_POS_ROT, this::handleVecDelta);
        protocol.registerClientbound(ClientboundPackets26_3.ENTITY_POSITION_SYNC, wrapper -> {
            final int entityId = wrapper.passthrough(Types.VAR_INT);
            final int pathType = wrapper.passthrough(Types.VAR_INT);
            if (pathType == 1) { // Stepped path
                final int steps = wrapper.passthrough(Types.VAR_INT);
                for (int i = 0; i < steps; i++) {
                    wrapper.passthrough(Types.DOUBLE); // X
                    wrapper.passthrough(Types.DOUBLE); // Y
                    wrapper.passthrough(Types.DOUBLE); // Z
                    wrapper.passthrough(Types.VAR_INT); // Ticks
                }
                wrapper.write(Types.BOOLEAN, false); // Start immediately
            } else {
                wrapper.passthrough(Types.DOUBLE); // X
                wrapper.passthrough(Types.DOUBLE); // Y
                wrapper.passthrough(Types.DOUBLE); // Z
            }

            final float yRot = wrapper.passthrough(Types.FLOAT);
            wrapper.passthrough(Types.FLOAT); // X rot

            // Write the last head rotation sent, fall back to body rotation
            final TrackedEntity entity = tracker(wrapper.user()).entity(entityId);
            final HeadYawStorage headYawStorage = entity != null ? entity.get(HeadYawStorage.class) : null;
            wrapper.write(Types.FLOAT, headYawStorage != null ? headYawStorage.headYaw() * 360F / 256F : yRot); // Y head rot
        });

        protocol.appendClientbound(ClientboundPackets26_3.ADD_ENTITY, wrapper -> {
            final int entityId = wrapper.get(Types.VAR_INT, 0);
            final byte headYaw = wrapper.get(Types.BYTE, 2);
            storeHeadYaw(wrapper, entityId, headYaw);
        });
        protocol.registerClientbound(ClientboundPackets26_3.ROTATE_HEAD, wrapper -> {
            final int entityId = wrapper.passthrough(Types.VAR_INT);
            final byte headYaw = wrapper.passthrough(Types.BYTE);
            storeHeadYaw(wrapper, entityId, headYaw);
        });

        protocol.registerClientbound(ClientboundPackets26_3.DEBUG_ENTITY_VALUE, wrapper -> {
            wrapper.passthrough(Types.VAR_INT); // Entity id
            final int subscriptionId = wrapper.passthrough(Types.VAR_INT);
            final boolean hasValue = wrapper.passthrough(Types.BOOLEAN);
            if (hasValue && subscriptionId == ENTITY_PATHS_SUBSCRIPTION_ID) {
                wrapper.passthroughAll(); // Path and max node distance
                wrapper.write(Types.VAR_INT, 0); // Stuck countdown
            }
        });
    }

    private void trackItem(final PacketWrapper wrapper, final int containerId, final int slot, final @Nullable ItemBase item, final boolean mapped) {
        final ProtocolStorables26_4 storables = wrapper.user().storables(protocol);
        final int heldSlot;
        if (containerId == 0) {
            heldSlot = slot - 36; // Hotbar, then off hand
        } else if (containerId == storables.containerId() && storables.containerSize() > 36) {
            heldSlot = slot - storables.containerSize() + 9; // Hotbar at the end
        } else {
            Arrays.fill(storables.releaseSafeItems(), false);
            return;
        }
        if (heldSlot < 0 || heldSlot > OFF_HAND_SLOT) {
            return;
        }

        boolean releaseSafe = true;
        if (item != null && item.amount() > 0) {
            final FullMappings mappings = protocol.getMappingData().getFullItemMappings();
            final String identifier = mapped ? mappings.mappedIdentifier(item.identifier()) : mappings.identifier(item.identifier());
            releaseSafe = !"minecraft:bow".equals(identifier) && !"minecraft:crossbow".equals(identifier) && !"minecraft:trident".equals(identifier);
        }
        storables.releaseSafeItems()[heldSlot] = releaseSafe;
    }

    private void storeHeadYaw(final PacketWrapper wrapper, final int entityId, final byte headYaw) {
        final TrackedEntity entity = tracker(wrapper.user()).entity(entityId);
        if (entity == null) {
            return;
        }

        final HeadYawStorage headYawStorage = entity.get(HeadYawStorage.class);
        if (headYawStorage != null) {
            headYawStorage.setHeadYaw(headYaw);
        } else {
            entity.put(new HeadYawStorage(headYaw));
        }
    }

    private void storeBiomeZoomSeed(final PacketWrapper wrapper) {
        final long seed = wrapper.read(Types.LONG);
        final ProtocolStorables26_4 storables = wrapper.user().storables(protocol);
        storables.setBiomeZoomSeed(seed);
    }

    private void handleVecDelta(final PacketWrapper wrapper) {
        wrapper.passthrough(Types.VAR_INT); // Entity ID

        final int flags = wrapper.passthrough(Types.VAR_INT);
        if ((flags >> 1) != 0) {
            wrapper.write(Types.BOOLEAN, false); // Start immediately
        }
    }

    @Override
    protected void registerRewrites() {
        final EntityDataTypes26_3 entityDataTypes = protocol.mappedTypes().entityDataTypes();
        dataTypeMapper().register();
        registerEntityDataTypeHandler(
            entityDataTypes.itemType,
            entityDataTypes.blockStateType,
            entityDataTypes.optionalBlockStateType,
            entityDataTypes.particleType,
            entityDataTypes.particlesType,
            entityDataTypes.componentType,
            entityDataTypes.optionalComponentType
        );

        filter().type(EntityTypes26_4.ZOMBIE).addIndex(19); // Frotsbite conversion
    }

    @Override
    public EntityType typeFromId(final int type) {
        return EntityTypes26_4.getTypeFromId(type);
    }
}

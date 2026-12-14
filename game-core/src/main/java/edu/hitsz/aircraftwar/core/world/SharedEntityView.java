package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.entity.FlyingObject;
import java.util.UUID;

/** 局内实体编号和子弹归属的不可变值。敌机及敌弹的 ownerPlayerId 为 null。 */
public final class SharedEntityView {
    private final long entityId;
    private final UUID ownerPlayerId;
    private final EntityView entity;

    SharedEntityView(long entityId, UUID ownerPlayerId, FlyingObject entity) {
        this.entityId = entityId;
        this.ownerPlayerId = ownerPlayerId;
        this.entity = EntityView.of(entity);
    }

    public long getEntityId() { return entityId; }
    public UUID getOwnerPlayerId() { return ownerPlayerId; }
    public EntityView getEntity() { return entity; }
}

package com.eli.townsfolk.block;

import com.eli.townsfolk.text.Text;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup.Provider;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Stores memorial data at a grave independently of the original resident entity. */
public class GravestoneEntity extends BlockEntity {
    private String who = "";
    private Component epitaph = Component.empty();
    private long day = -1L;
    private int ageDays = -1;
    private java.util.UUID person;
    private java.util.UUID village;
    private String profession = "";

    public java.util.UUID person() {
        return person;
    }

    public java.util.UUID village() {
        return village;
    }

    public String profession() {
        return profession;
    }

    public void link(java.util.UUID village, java.util.UUID person, String profession) {
        this.village = village;
        this.person = person;
        this.profession = profession;
        setChanged();
        if (level != null)
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    public GravestoneEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.GRAVESTONE.get(), pos, state);
    }

    public void inscribe(String who, Component epitaph, long day, int ageDays) {
        this.who = who;
        this.epitaph = epitaph;
        this.day = day;
        this.ageDays = ageDays;
        this.setChanged();
        if (this.level != null) {
            this.level.sendBlockUpdated(
                    this.getBlockPos(), this.getBlockState(), this.getBlockState(), 3);
        }
    }

    public String who() {
        return this.who;
    }

    public Component epitaph() {
        return this.epitaph;
    }

    public long day() {
        return this.day;
    }

    public int ageDays() {
        return this.ageDays;
    }

    @Override
    protected void loadAdditional(CompoundTag tag, Provider provider) {
        super.loadAdditional(tag, provider);
        this.who = tag.getString("Who");
        this.epitaph = Text.load(tag, "Epitaph");
        this.day = tag.contains("Day") ? tag.getLong("Day") : -1L;
        this.ageDays = tag.contains("Age") ? tag.getInt("Age") : -1;
        person = tag.hasUUID("Person") ? tag.getUUID("Person") : null;
        village = tag.hasUUID("Village") ? tag.getUUID("Village") : null;
        profession = tag.getString("Profession");
    }

    @Override
    protected void saveAdditional(CompoundTag tag, Provider provider) {
        super.saveAdditional(tag, provider);
        tag.putString("Who", this.who);
        Text.save(tag, "Epitaph", this.epitaph);
        tag.putLong("Day", this.day);
        tag.putInt("Age", this.ageDays);
        if (person != null) tag.putUUID("Person", person);
        if (village != null) tag.putUUID("Village", village);
        if (!profession.isEmpty()) tag.putString("Profession", profession);
    }

    @Override
    public CompoundTag getUpdateTag(Provider provider) {
        return this.saveWithoutMetadata(provider);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}

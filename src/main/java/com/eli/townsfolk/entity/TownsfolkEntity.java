package com.eli.townsfolk.entity;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.TownsfolkConfig;
import com.eli.townsfolk.entity.TownsfolkEntity.Action;
import com.eli.townsfolk.entity.ai.AbstractWorkGoal;
import com.eli.townsfolk.entity.ai.DutyGoal;
import com.eli.townsfolk.entity.ai.EverydayGoal;
import com.eli.townsfolk.entity.ai.OpenGateGoal;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.guard.GuardKit;
import com.eli.townsfolk.entity.ai.guard.GuardPatrolGoal;
import com.eli.townsfolk.entity.ai.household.SleepGoal;
import com.eli.townsfolk.entity.ai.nav.PassageJumpControl;
import com.eli.townsfolk.entity.ai.nav.RoadPathNavigation;
import com.eli.townsfolk.entity.ai.social.AttendSchoolGoal;
import com.eli.townsfolk.entity.ai.venue.VenueBehavior;
import com.eli.townsfolk.entity.resident.ResidentAttributes;
import com.eli.townsfolk.entity.resident.ResidentCompanions;
import com.eli.townsfolk.entity.resident.ResidentDeath;
import com.eli.townsfolk.entity.resident.ResidentFamily;
import com.eli.townsfolk.entity.resident.ResidentGoals;
import com.eli.townsfolk.entity.resident.ResidentHousing;
import com.eli.townsfolk.entity.resident.ResidentIllness;
import com.eli.townsfolk.entity.resident.ResidentInteraction;
import com.eli.townsfolk.entity.resident.ResidentJourney;
import com.eli.townsfolk.entity.resident.ResidentJustice;
import com.eli.townsfolk.entity.resident.ResidentMobility;
import com.eli.townsfolk.entity.resident.ResidentMood;
import com.eli.townsfolk.entity.resident.ResidentProgress;
import com.eli.townsfolk.entity.resident.ResidentRelationships;
import com.eli.townsfolk.entity.resident.ResidentShop;
import com.eli.townsfolk.entity.resident.ResidentSupplies;
import com.eli.townsfolk.entity.resident.ResidentWallet;
import com.eli.townsfolk.network.MayorDataPayload;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.book.ServiceReport;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.community.VillageEvent;
import com.eli.townsfolk.village.health.Hospital;
import com.eli.townsfolk.village.health.PatientRecord;
import com.eli.townsfolk.village.justice.JailCells;
import com.eli.townsfolk.village.security.VillageWatch;
import com.eli.townsfolk.village.work.ProfessionState;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
import com.eli.townsfolk.village.work.WorkState;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup.Provider;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.RandomSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Entity.RemovalReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier.Builder;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.npc.Npc;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.Merchant;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jspecify.annotations.Nullable;

/**
 * A persistent resident with a profession, inventory, household and AI goals. Server logic owns
 * decisions and saved data. Synchronized fields provide the client with the visible state.
 */
public class TownsfolkEntity extends PathfinderMob implements Npc, Merchant {
    private static final EntityDataAccessor<String> DATA_PROFESSION =
            SynchedEntityData.defineId(TownsfolkEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Boolean> DATA_FEMALE =
            SynchedEntityData.defineId(TownsfolkEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_WEDDING =
            SynchedEntityData.defineId(TownsfolkEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> DATA_COSTUME =
            SynchedEntityData.defineId(TownsfolkEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_SKIN =
            SynchedEntityData.defineId(TownsfolkEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DATA_CHILD =
            SynchedEntityData.defineId(TownsfolkEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_WORKING =
            SynchedEntityData.defineId(TownsfolkEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<String> DATA_INFO =
            SynchedEntityData.defineId(TownsfolkEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> DATA_ROUTINE =
            SynchedEntityData.defineId(TownsfolkEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Component> DATA_LODGING =
            SynchedEntityData.defineId(TownsfolkEntity.class, EntityDataSerializers.COMPONENT);
    private static final EntityDataAccessor<String> DATA_FOLK_NAME =
            SynchedEntityData.defineId(TownsfolkEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> DATA_VILLAGE_NAME =
            SynchedEntityData.defineId(TownsfolkEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> DATA_SURNAME =
            SynchedEntityData.defineId(TownsfolkEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> DATA_FAMILY =
            SynchedEntityData.defineId(TownsfolkEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> DATA_TRAITS =
            SynchedEntityData.defineId(TownsfolkEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> DATA_RECORD =
            SynchedEntityData.defineId(TownsfolkEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Component> DATA_SERVICES =
            SynchedEntityData.defineId(TownsfolkEntity.class, EntityDataSerializers.COMPONENT);
    private static final EntityDataAccessor<Component> DATA_ACTIVITY =
            SynchedEntityData.defineId(TownsfolkEntity.class, EntityDataSerializers.COMPONENT);
    private static final EntityDataAccessor<String> DATA_INVENTORY =
            SynchedEntityData.defineId(TownsfolkEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> DATA_ACTION =
            SynchedEntityData.defineId(TownsfolkEntity.class, EntityDataSerializers.INT);
    // Transient, independent of the sitting and talking animations. Never loaded from a save.
    private static final EntityDataAccessor<Boolean> DATA_BATHING =
            SynchedEntityData.defineId(TownsfolkEntity.class, EntityDataSerializers.BOOLEAN);

    public boolean isBathing() {
        return this.entityData.get(DATA_BATHING);
    }

    private static final EntityDataAccessor<String> DATA_TRADE =
            SynchedEntityData.defineId(TownsfolkEntity.class, EntityDataSerializers.STRING);

    public Profession formerTrade() {
        return Profession.byKey(this.entityData.get(DATA_TRADE));
    }

    public void showTrade(Profession role) {
        this.entityData.set(DATA_TRADE, role.key());
    }

    public void setBathing(boolean bathing) {
        this.entityData.set(DATA_BATHING, bathing);
    }

    private static final EntityDataAccessor<Component> DATA_STATUS =
            SynchedEntityData.defineId(TownsfolkEntity.class, EntityDataSerializers.COMPONENT);
    private static final EntityDataAccessor<String> DATA_SETTINGS =
            SynchedEntityData.defineId(TownsfolkEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> DATA_THOUGHT =
            SynchedEntityData.defineId(TownsfolkEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_WAGON =
            SynchedEntityData.defineId(TownsfolkEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_PARCELS =
            SynchedEntityData.defineId(TownsfolkEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_HEALTH_SIGNS =
            SynchedEntityData.defineId(TownsfolkEntity.class, EntityDataSerializers.INT);
    public final PatientRecord patientRecord = new PatientRecord();
    private static final EntityDataAccessor<Component> DATA_CHART =
            SynchedEntityData.defineId(TownsfolkEntity.class, EntityDataSerializers.COMPONENT);

    public Component chart() {
        return this.entityData.get(DATA_CHART);
    }

    public void showChart(Component chart) {
        this.entityData.set(DATA_CHART, chart);
    }

    public int healthSigns() {
        return this.entityData.get(DATA_HEALTH_SIGNS);
    }

    public void showHealth(int flags) {
        this.entityData.set(DATA_HEALTH_SIGNS, flags);
    }

    public int courierCartId() {
        return this.entityData.get(DATA_WAGON);
    }

    public int courierLoad() {
        return this.entityData.get(DATA_PARCELS);
    }

    public void showCargo(int cartId, int amount) {
        this.entityData.set(DATA_WAGON, cartId);
        this.entityData.set(DATA_PARCELS, Math.clamp(amount, 0, 32));
    }

    public static final int SKIN_COUNT = 4;
    public static final int CHILD_GROW_TICKS = 24000;
    public static final int RECRUIT_COST = 8;
    public static final String[] MALE_NAMES = ResidentNames.MALE_NAMES;
    public static final String[] FEMALE_NAMES = ResidentNames.FEMALE_NAMES;
    public static final String[] SURNAMES = ResidentNames.SURNAMES;
    private final ResidentIllness illness = new ResidentIllness();
    private final ResidentJustice justice = new ResidentJustice();
    private final ResidentShop shop = new ResidentShop();
    private final ResidentRelationships relationships = new ResidentRelationships();
    private final ResidentMobility mobility = new ResidentMobility();
    private final ResidentJourney journey = new ResidentJourney();
    private final ResidentWallet wallet = new ResidentWallet();
    private final ResidentMood mood = new ResidentMood();
    private final ResidentProgress progress = new ResidentProgress();

    private @Nullable UUID swornTo;
    private int swornEra;
    private boolean walkingHome;
    private int hunger = 80;
    private float starvationDamage;
    private int happiness = 60;
    public final ProfessionState services = new ProfessionState();
    public static final int ILL_THRESHOLD = 30;
    public static final int GRAVE_THRESHOLD = 85;
    public static final int APPRENTICESHIP = 3600;
    private @Nullable UUID villageId;
    private @Nullable BlockPos homeBed;
    private String surname = "";
    private final ResidentFamily family = new ResidentFamily();
    // Negative dates are valid for adults who predate the village calendar.
    public static final long UNKNOWN_BIRTH = Long.MIN_VALUE;
    private long lastGatheredDay = Long.MIN_VALUE;
    private Personality personality = Personality.CHEERFUL;
    private Hobby hobby = Hobby.WALKING;
    private @Nullable BlockPos favouritePlace;
    private @Nullable UUID favouritePerson;
    private String favouritePersonName = "";
    private int decorations;
    private long lastDecoratedDay = Long.MIN_VALUE;
    private long lastDonationDay = Long.MIN_VALUE;
    private long lastRoomDay = Long.MIN_VALUE;
    private static final String EXILED_FROM = "townsfolk:exiled_from";
    public final SimpleContainer inventory = new SimpleContainer(8);
    private int infoTimer;
    private @Nullable UUID chatPartner;
    private int chatTimer;
    private int chatCooldown;
    private ItemStack tool = ItemStack.EMPTY;
    private Thought thought = Thought.NONE;
    private int thoughtTimer;
    private int blessBonus;
    private int blessTimer;
    private static final ResourceLocation BLESS_SPEED = Townsfolk.id("blessing");
    private boolean blessSpeedApplied;
    private @Nullable BlockPos postPos;
    private @Nullable BlockPos claimedTree;
    private @Nullable UUID claimedAnimal;
    private @Nullable BlockPos claimedSeat;
    private boolean tagIt;
    private @Nullable UUID petId;
    private @Nullable UUID mountId;
    public static final int EXPLORER_COSTUME = 99;
    public static final int CARAVAN_GUARD_COSTUME = 98;
    private boolean caravanGuard;
    private transient boolean diedOfOldAge;
    private long homeSince = -4611686018427387904L;
    private transient @Nullable Village villageCache;
    private transient long villageCacheTick = -1L;
    public static final int FRIENDLY = 35;
    public static final int DEAR = 70;
    public static final int DEBT_FLOOR = -1000;
    public static final long DESTITUTE_AFTER = 12000L;
    private transient @Nullable UUID attendingPlayer;
    private transient int attendTimer;
    public static final int RATIONS = 3;
    private @Nullable BlockPos heldGate;
    private int gateHeldAt;

    /** Minecraft requires navigation and persistence to be configured during mob construction. */
    @SuppressWarnings("this-escape") // Vanilla mob configuration calls overridable methods here.
    public TownsfolkEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        this.setPersistenceRequired();
        this.setCanPickUpLoot(false);
        this.jumpControl = new PassageJumpControl(this);
        ((GroundPathNavigation) this.getNavigation()).setCanOpenDoors(true);
        this.getNavigation().getNodeEvaluator().setCanPassDoors(true);
        this.setPathfindingMalus(PathType.DANGER_FIRE, 16.0F);
        this.setPathfindingMalus(PathType.DAMAGE_FIRE, -1.0F);
        this.setPathfindingMalus(PathType.WATER, 24.0F);
        this.setPathfindingMalus(PathType.WATER_BORDER, 12.0F);
    }

    public static Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.MOVEMENT_SPEED, 0.38)
                .add(Attributes.ATTACK_DAMAGE, 2.0)
                .add(Attributes.FOLLOW_RANGE, 40.0)
                .add(Attributes.ARMOR, 0.0);
    }

    @Override
    protected void defineSynchedData(
            net.minecraft.network.syncher.SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_THOUGHT, 0);
        builder.define(DATA_WAGON, -1);
        builder.define(DATA_PARCELS, 0);
        builder.define(DATA_HEALTH_SIGNS, 0);
        builder.define(DATA_CHART, Component.empty());
        builder.define(DATA_PROFESSION, Profession.UNEMPLOYED.key());
        builder.define(DATA_FEMALE, false);
        builder.define(DATA_WEDDING, false);
        builder.define(DATA_COSTUME, 0);
        builder.define(DATA_SKIN, 0);
        builder.define(DATA_CHILD, false);
        builder.define(DATA_WORKING, false);
        builder.define(DATA_INFO, "");
        builder.define(DATA_ROUTINE, "[]");
        builder.define(DATA_LODGING, Component.empty());
        builder.define(DATA_FOLK_NAME, "Townsfolk");
        builder.define(DATA_VILLAGE_NAME, "");
        builder.define(DATA_SURNAME, "");
        builder.define(DATA_FAMILY, "");
        builder.define(DATA_TRAITS, "");
        builder.define(DATA_RECORD, "");
        builder.define(DATA_ACTIVITY, Component.empty());
        builder.define(DATA_SERVICES, Component.empty());
        builder.define(DATA_INVENTORY, "");
        builder.define(DATA_ACTION, 0);
        builder.define(DATA_BATHING, false);
        builder.define(DATA_TRADE, Profession.UNEMPLOYED.key());
        builder.define(DATA_STATUS, Component.empty());
        builder.define(DATA_SETTINGS, "1,1000,11000,0,0,2");
    }

    public Profession getProfession() {
        return Profession.byKey(this.entityData.get(DATA_PROFESSION));
    }

    /**
     * Temporary shifts do not change the home, drop personal possessions, or transfer an owner's
     * stock.
     */
    public void reliefShift(Profession role) {
        if (this.level().isClientSide || role == getProfession()) return;
        shop.closeCounter(this);
        this.entityData.set(DATA_PROFESSION, role.key());
        shop.resetOffers();
        this.registerGoals();
        this.applyStatsToAttributes();
        if (getVillage() != null) {
            getVillage().invalidateProfessionCounts();
            getVillage().noteResident(this);
        }
    }

    /**
     * Changes job-specific state and rebuilds affected goals. Call on the logical server when
     * assigning a new profession.
     */
    public void setProfession(Profession profession) {
        if (profession == Profession.GUARD && this.isMarried()) return;
        Profession previousTrade = this.getProfession();
        this.entityData.set(DATA_PROFESSION, profession.key());
        if (profession == Profession.CHILD) {
            this.setChild(true);
        }

        if (previousTrade != profession) {
            Village village = this.getVillage();
            if (village != null) village.invalidateProfessionCounts();
            if (this.level() instanceof ServerLevel level
                    && level.getEntity(this.getUUID()) == this) {
                VillageManager manager = VillageManager.get(level);
                manager.untrackResident(this, this.getVillageId());
                manager.trackResident(this);
            }
            if (!this.level().isClientSide && this.getVillage() != null) {
                if (this.getVillage().farms.get(this.getUUID()) != null)
                    this.getVillage()
                            .record(
                                    Calendar.day(this.level()),
                                    VillageEvent.Kind.NOTE,
                                    Text.t(
                                            "village.upgrade.assignment_removed",
                                            this.getFullName()));
                this.getVillage().families.professionChanged(this.getUUID());
                this.getVillage().farms.remove(this.getUUID());
                if (profession == Profession.GUARD
                        || previousTrade == Profession.GUARD
                                && profession != Profession.PENSIONER) {
                    this.getVillage().releaseBed(this.getUUID());
                    this.homeBed = null;
                }
            }
            shop.resetOffers();
            if (!this.level().isClientSide && previousTrade == Profession.GUARD && this.isSworn()) {
                Village town = this.getVillage();
                if (town != null) {
                    town.noteReleased(this.getUUID());
                }

                this.dismiss();
            }

            if (!this.level().isClientSide) {
                shop.closeCounter(this);
            }

            if (!this.level().isClientSide) {
                ProfessionBuildings.releaseShop(this);
                this.services.dropSupplies(this);
                Hospital.release(this);
                if (profession != Profession.PENSIONER) ResidentSupplies.dropInventory(this);
                if (this.hasTool()) {
                    this.spawnAtLocation(this.getTool());
                    this.setTool(ItemStack.EMPTY);
                }

                if (previousTrade == Profession.GUARD) {
                    ResidentSupplies.dropIssuedKit(this);
                }

                this.registerGoals();
                boolean healthyRecruit =
                        profession == Profession.GUARD && this.getHealth() >= this.getMaxHealth();
                this.applyStatsToAttributes();
                if (healthyRecruit) this.setHealth(this.getMaxHealth());
            }
        }
    }

    public boolean isFemale() {
        return this.entityData.get(DATA_FEMALE);
    }

    public boolean inWeddingDress() {
        return this.entityData.get(DATA_WEDDING);
    }

    public boolean isCaravanGuard() {
        return this.caravanGuard;
    }

    public void setCaravanGuard(boolean caravanGuard) {
        this.caravanGuard = caravanGuard;
    }

    public void refreshGoals() {
        this.registerGoals();
    }

    public int getCostume() {
        return this.entityData.get(DATA_COSTUME);
    }

    public void setCostume(int costume) {
        if (this.entityData.get(DATA_COSTUME) != costume) {
            this.entityData.set(DATA_COSTUME, costume);
        }
    }

    public void setWeddingDress(boolean weddingDress) {
        if (this.entityData.get(DATA_WEDDING) != weddingDress) {
            this.entityData.set(DATA_WEDDING, weddingDress);
        }
    }

    public void setFemale(boolean female) {
        this.entityData.set(DATA_FEMALE, female);
    }

    public int getSkin() {
        return this.entityData.get(DATA_SKIN);
    }

    public void setSkin(int skin) {
        this.entityData.set(DATA_SKIN, Math.floorMod(skin, 4));
    }

    public boolean isChild() {
        return this.entityData.get(DATA_CHILD);
    }

    public void setChild(boolean child) {
        boolean isChild = this.isChild();
        this.entityData.set(DATA_CHILD, child);
        if (isChild != child) {
            this.refreshDimensions();
        }
    }

    @Override
    public boolean isBaby() {
        return this.isChild();
    }

    public boolean isWorking() {
        return this.entityData.get(DATA_WORKING);
    }

    public void setWorking(boolean working) {
        if (this.isWorking() != working) {
            this.entityData.set(DATA_WORKING, working);
        }

        if (working) {
            this.setAction(TownsfolkEntity.Action.WORK);
        } else if (this.getAction() == TownsfolkEntity.Action.WORK) {
            this.setAction(TownsfolkEntity.Action.IDLE);
        }
    }

    public TownsfolkEntity.Action getAction() {
        int count = this.entityData.get(DATA_ACTION);
        TownsfolkEntity.Action[] actions = TownsfolkEntity.Action.values();
        return count >= 0 && count < actions.length ? actions[count] : TownsfolkEntity.Action.IDLE;
    }

    public void setAction(TownsfolkEntity.Action action) {
        if (this.getAction() != action) {
            this.entityData.set(DATA_ACTION, action.ordinal());
        }
    }

    public Component getWorkStatus() {
        return this.entityData.get(DATA_STATUS);
    }

    public String getVillageSettings() {
        return this.entityData.get(DATA_SETTINGS);
    }

    public void sendMayorSheet(Player player) {
        Village village = this.getVillage();
        if (player instanceof ServerPlayer viewer && village != null) {
            if (this.level() instanceof ServerLevel level) {
                village.reconcileRetinue(level, Calendar.day(level));
                int count = !village.isOwned() ? 0 : (village.isOwner(player.getUUID()) ? 1 : 2);
                int trust = this.regard(player.getUUID());
                PacketDistributor.sendToPlayer(
                        viewer,
                        new MayorDataPayload(
                                this.getId(),
                                village.name,
                                village.taxRate,
                                village.workStart,
                                village.workEnd,
                                village.wealth(level),
                                village.workingResidents(),
                                village.exportLevel,
                                count,
                                trust,
                                Village.CHARTER_TRUST,
                                village.retinueSize(),
                                village.retinueCap(),
                                village.ownerName,
                                village.mayGovern(player),
                                village.canClaim(player, trust)));
            }
        }
    }

    public void refreshVillageSettings() {
        Village village = this.getVillage();
        if (village != null) {
            int count =
                    this.level() instanceof ServerLevel level
                            ? village.wealth(level)
                            : village.coffers;
            var text =
                    village.taxRate
                            + ","
                            + village.workStart
                            + ","
                            + village.workEnd
                            + ","
                            + count
                            + ","
                            + village.workingResidents()
                            + ","
                            + village.exportLevel;
            if (!text.equals(this.entityData.get(DATA_SETTINGS))) {
                this.entityData.set(DATA_SETTINGS, text);
            }
        }
    }

    public WorkState workState = WorkState.IDLE;

    public WorkState getWorkState() {
        if (isSleeping()) return WorkState.REST;
        if (isWorking()) return WorkState.WORK;
        if (activeRoute() != null
                && (workState == WorkState.BLOCKED
                        || workState == WorkState.IDLE
                        || workState == WorkState.SEARCH)) return WorkState.TRAVEL;
        return workState;
    }

    public void clearBlockedRouteStatus() {
        if (WorkState.message(this.getWorkStatus()) == WorkState.BLOCKED)
            this.setWorkStatus(Component.empty());
        else if (workState == WorkState.BLOCKED) workState = WorkState.IDLE;
    }

    public @Nullable Path activeRoute() {
        var traveler =
                this.getVehicle() instanceof AbstractHorse horse
                        ? horse.getNavigation()
                        : this.getNavigation();
        var path = traveler.getPath();
        return path == null || path.isDone() ? null : path;
    }

    public boolean activeGoal(Class<?> type) {
        return this.goalSelector.getAvailableGoals().stream()
                .anyMatch(g -> g.isRunning() && type.isInstance(g.getGoal()));
    }

    public void setWorkStatus(Component workStatus) {
        this.workState = WorkState.message(workStatus);
        if (!this.getWorkStatus().equals(workStatus)) {
            this.entityData.set(DATA_STATUS, workStatus);
        }
    }

    private boolean manualName;
    private boolean deathRecorded;

    @Override
    public void setCustomName(@Nullable Component name) {
        super.setCustomName(name);
        if (name != null
                && this.entityData != null
                && !name.getString().equals(this.getFolkName())) {
            this.manualName = true;
            this.entityData.set(DATA_FOLK_NAME, name.getString());
        }
    }

    public String getFolkName() {
        return this.entityData.get(DATA_FOLK_NAME);
    }

    public void setFolkName(String folkName) {
        this.entityData.set(DATA_FOLK_NAME, folkName);
        this.setCustomName(Text.literal(folkName));
        this.setCustomNameVisible(false);
    }

    public String getFullName() {
        var surname = this.getSurname();
        return surname.isEmpty() ? this.getFolkName() : this.getFolkName() + " " + surname;
    }

    public String getSurname() {
        return this.entityData.get(DATA_SURNAME);
    }

    public void setSurname(String surname) {
        this.surname = surname == null ? "" : RussianNames.surnameFor(surname, this.isFemale());
        this.entityData.set(DATA_SURNAME, this.surname);
        this.refreshFamilyData();
    }

    public @Nullable UUID getSpouse() {
        return family.spouse();
    }

    public String getSpouseName() {
        return family.spouseName();
    }

    public boolean isMarried() {
        return family.spouse() != null;
    }

    /** Update both residents and register the household once both sides accept the match. */
    public void marry(TownsfolkEntity partner) {
        if (this == partner
                || this.getProfession() == Profession.GUARD
                || partner.getProfession() == Profession.GUARD
                || this.isMarried()
                || partner.isMarried()
                || this.isChild()
                || partner.isChild()
                || this.isRelatedTo(partner)) return;
        family.linkSpouse(partner.getUUID(), partner.getFolkName());
        partner.family.linkSpouse(getUUID(), getFolkName());
        TownsfolkEntity husband = this.isFemale() ? partner : this;
        TownsfolkEntity wife = this.isFemale() ? this : partner;
        if (husband.getSurname().isEmpty()) {
            husband.setSurname(randomSurname(husband.getRandom()));
        }

        wife.setSurname(husband.getSurname());
        if (getVillage() != null && getVillage() == partner.getVillage())
            getVillage().families.married(husband, wife);
        this.addHappiness(25);
        partner.addHappiness(25);
        this.refreshFamilyData();
        partner.refreshFamilyData();
    }

    public void widow() {
        family.widow();
        this.refreshFamilyData();
    }

    public @Nullable UUID getMotherId() {
        return family.mother();
    }

    public @Nullable UUID getFatherId() {
        return family.father();
    }

    public List<UUID> getChildren() {
        return family.children();
    }

    public void addChild(UUID id) {
        family.addChild(id);
        this.refreshFamilyData();
    }

    public boolean hasKin() {
        return family.hasKin();
    }

    /** Check recorded ancestors and the local links still available outside a loaded town. */
    public boolean isRelatedTo(TownsfolkEntity resident) {
        UUID other = resident.getUUID();
        if (getVillage() != null && getVillage().historyFamily.related(getUUID(), other))
            return true;
        return family.related(getUUID(), resident.family, other);
    }

    public long getBirthDay() {
        return family.birthDay();
    }

    public Personality getPersonality() {
        return this.personality;
    }

    public void setPersonality(Personality personality) {
        this.personality = personality;
        this.refreshTraits();
    }

    public Hobby getHobby() {
        return this.hobby;
    }

    public void setHobby(Hobby hobby) {
        this.hobby = hobby;
        this.refreshTraits();
    }

    public @Nullable BlockPos getFavouritePlace() {
        return this.favouritePlace;
    }

    public void setFavouritePlace(@Nullable BlockPos favouritePlace) {
        this.favouritePlace = favouritePlace;
    }

    public @Nullable UUID getFavouritePerson() {
        return this.favouritePerson;
    }

    public String getFavouritePersonName() {
        return this.favouritePersonName;
    }

    public void setFavouritePerson(@Nullable TownsfolkEntity favouritePerson) {
        this.favouritePerson = favouritePerson == null ? null : favouritePerson.getUUID();
        this.favouritePersonName = favouritePerson == null ? "" : favouritePerson.getFolkName();
        this.refreshTraits();
    }

    public int getDecorations() {
        return this.decorations;
    }

    public void addDecoration() {
        this.decorations++;
        this.refreshTraits();
    }

    public Crime getWantedFor() {
        return justice.getWantedFor();
    }

    public boolean isWanted() {
        return justice.isWanted();
    }

    public void setWanted(Crime wantedFor, @Nullable UUID victim, int stolenValue) {
        justice.setWanted(this, wantedFor, victim, stolenValue);
    }

    public void clearWanted() {
        justice.clearWanted(this);
    }

    public @Nullable UUID getVictim() {
        return justice.getVictim();
    }

    public int getStolenValue() {
        return justice.getStolenValue();
    }

    public int getConvictions() {
        return justice.getConvictions();
    }

    public void addConviction() {
        justice.addConviction(this);
    }

    public long getJailUntil() {
        return justice.getJailUntil();
    }

    public boolean isJailed() {
        return justice.isJailed();
    }

    public void jail(long jailUntil) {
        justice.jail(this, jailUntil);
    }

    public void release() {
        justice.release(this);
    }

    public boolean isAwaitingJudgement() {
        return justice.isAwaitingJudgement();
    }

    public void setAwaitingJudgement(boolean awaitingJudgement) {
        justice.setAwaitingJudgement(this, awaitingJudgement);
    }

    public @Nullable UUID getArrestingGuard() {
        return justice.getArrestingGuard();
    }

    public void setArrestingGuard(@Nullable UUID arrestingGuard) {
        justice.setArrestingGuard(arrestingGuard);
    }

    public boolean isUnderArrest() {
        return justice.isUnderArrest();
    }

    public int grudge(UUID id) {
        return justice.grudge(id);
    }

    public void addGrudge(UUID id, int count) {
        justice.addGrudge(this, id, count);
    }

    public long getLastCrimeDay() {
        return justice.getLastCrimeDay();
    }

    public void setLastCrimeDay(long lastCrimeDay) {
        justice.setLastCrimeDay(lastCrimeDay);
    }

    public int getHardshipDays() {
        return justice.getHardshipDays();
    }

    public void noteHardship(boolean struggling) {
        justice.noteHardship(struggling);
    }

    public String getRecord() {
        return this.entityData.get(DATA_RECORD);
    }

    public void refreshRecord() {
        if (!this.level().isClientSide) {
            long day = Calendar.day(this.level());
            String text = justice.summary(day);
            if (!text.equals(this.entityData.get(DATA_RECORD))) {
                this.entityData.set(DATA_RECORD, text);
            }
        }
    }

    public long getLastDonationDay() {
        return this.lastDonationDay;
    }

    public void setLastDonationDay(long lastDonationDay) {
        this.lastDonationDay = lastDonationDay;
    }

    public long getLastRoomDay() {
        return this.lastRoomDay;
    }

    public void setLastRoomDay(long lastRoomDay) {
        this.lastRoomDay = lastRoomDay;
    }

    public long getLastDecoratedDay() {
        return this.lastDecoratedDay;
    }

    public void setLastDecoratedDay(long lastDecoratedDay) {
        this.lastDecoratedDay = lastDecoratedDay;
    }

    public String getTraits() {
        return this.entityData.get(DATA_TRAITS);
    }

    public void refreshTraits() {
        if (!this.level().isClientSide) {
            var text =
                    Text.row(
                                    this.personality.displayName,
                                    this.hobby.displayName,
                                    this.favouritePersonName,
                                    this.decorations)
                            .toString();
            if (!text.equals(this.entityData.get(DATA_TRAITS))) {
                this.entityData.set(DATA_TRAITS, text);
            }
        }
    }

    public long getLastGatheredDay() {
        return this.lastGatheredDay;
    }

    public void setLastGatheredDay(long lastGatheredDay) {
        this.lastGatheredDay = lastGatheredDay;
    }

    public void setBirthDay(long birthDay) {
        family.setBirthDay(birthDay);
        this.refreshFamilyData();
    }

    public int getAgeDays() {
        return family.ageDays(Calendar.day(this.level()));
    }

    public static String randomSurname(RandomSource random) {
        return RussianNames.surname(random);
    }

    public String getFamily() {
        return this.entityData.get(DATA_FAMILY);
    }

    public void refreshFamilyData() {
        if (!this.level().isClientSide) {
            String familyStatus =
                    Text.row(
                                    this.getSurname(),
                                    isMarried() ? getSpouseName() : "",
                                    this.getAgeDays(),
                                    getChildren().size())
                            .toString();
            if (!familyStatus.equals(this.entityData.get(DATA_FAMILY))) {
                this.entityData.set(DATA_FAMILY, familyStatus);
            }
        }
    }

    public String getVillageName() {
        return this.entityData.get(DATA_VILLAGE_NAME);
    }

    public String getInfo() {
        return this.entityData.get(DATA_INFO);
    }

    @Override
    public Component getDisplayName() {
        return Text.literal(this.getFullName())
                .withStyle(this.isChild() ? ChatFormatting.AQUA : ChatFormatting.YELLOW);
    }

    public int getBaseStat(Stat stat) {
        return progress.getBaseStat(stat);
    }

    public int getStat(Stat stat) {
        return progress.getStat(this, stat);
    }

    public void setStat(Stat stat, int count) {
        progress.setStat(stat, count);
    }

    public int getLevel() {
        return progress.getLevel();
    }

    public int getKills() {
        return progress.getKills();
    }

    public void noteKill(float factor) {
        progress.noteKill(this, factor);
    }

    public float veterancy() {
        return progress.veterancy(this);
    }

    public @Nullable UUID getSwornTo() {
        return this.swornTo;
    }

    public boolean isSworn() {
        return this.swornTo != null;
    }

    public boolean isSwornTo(UUID id) {
        return this.swornTo != null && this.swornTo.equals(id);
    }

    public void swearTo(UUID swornTo, int swornEra) {
        this.swornTo = swornTo;
        this.swornEra = swornEra;
        this.walkingHome = false;
    }

    public int getSwornEra() {
        return this.swornEra;
    }

    public void dismiss() {
        this.swornTo = null;
        this.swornEra = 0;
        this.walkingHome = true;
        this.homeSince = this.level().getGameTime();
        this.setPost(null);
    }

    public void takeRations() {
        for (int index = 0; index < this.inventory.getContainerSize(); index++) {
            ItemStack item = this.inventory.getItem(index);
            if (!item.isEmpty() && TradeTables.isEdible(item)) {
                ItemStack stack = item.split(1);
                FoodProperties foodProperties = stack.get(DataComponents.FOOD);
                this.feed(foodProperties != null ? foodProperties.nutrition() : 3);
                this.playSound(
                        SoundEvents.GENERIC_EAT, 0.6F, 1.0F + this.getRandom().nextFloat() * 0.2F);
                return;
            }
        }

        if (this.isSworn()) {
            this.setWorkStatus(
                    Text.t(
                            "text.townsfolk.townsfolkentity.hungry_hand_them_something_to_eat.ae26c7"));
        }
    }

    public long walkingHomeSince() {
        return this.homeSince;
    }

    public boolean isWalkingHome() {
        return this.walkingHome;
    }

    public void arrivedHome() {
        this.walkingHome = false;
    }

    public int getXp() {
        return progress.getXp();
    }

    public static int xpForLevel(int count) {
        return 100 * count * count;
    }

    public int getHunger() {
        return this.hunger;
    }

    /** Health used for triage excludes wounds caused by missed meals. */
    public float healthForTriage() {
        return Math.min(this.getMaxHealth(), this.getHealth() + this.starvationDamage);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        float before = this.getHealth();
        boolean hurt = super.hurt(source, amount);
        if (hurt
                && !this.level().isClientSide
                && source.getEntity() instanceof LivingEntity attacker
                && VillageWatch.threat(attacker)
                && getVillage() != null) getVillage().watch.alarm(this, attacker);
        if (hurt && source.is(net.minecraft.world.damagesource.DamageTypes.STARVE)) {
            this.starvationDamage += Math.max(0, before - this.getHealth());
        } else if (hurt
                && this.isAlive()
                && this.getHealth() < before
                && !this.level().isClientSide) {
            this.patientRecord.injury(this, source);
        }
        return hurt;
    }

    /** Mobs have no shield wear by default. Charge the real off-hand item for each block. */
    @Override
    protected void hurtCurrentlyUsedShield(float damage) {
        if (getProfession() == Profession.GUARD && getUseItem().is(Items.SHIELD)) {
            if (damage > 0 && level() instanceof ServerLevel server && getVillage() != null)
                getVillage().defense.shieldBlock(server, this);
            GuardKit.wear(this, EquipmentSlot.OFFHAND, 1 + (int) damage);
            if (getOffhandItem().isEmpty()) stopUsingItem();
        } else super.hurtCurrentlyUsedShield(damage);
    }

    @Override
    public void setHealth(float health) {
        if (this.starvationDamage > 0 && health > this.getHealth()) {
            float recovered = Math.min(health, this.getMaxHealth()) - this.getHealth();
            this.starvationDamage = Math.max(0, this.starvationDamage - recovered);
        }
        super.setHealth(health);
    }

    public int getHappiness() {
        return this.happiness;
    }

    public void addHappiness(int amount) {
        this.happiness = Math.max(0, Math.min(100, this.happiness + amount));
    }

    public void feed(int count) {
        this.hunger = Math.min(100, this.hunger + count * 4);
        this.addHappiness(2);
    }

    public boolean isHungry() {
        return this.hunger < 35;
    }

    public int getSickness() {
        return illness.getSickness();
    }

    public boolean isIll() {
        return illness.isIll(this);
    }

    public boolean isGravelyIll() {
        return illness.isGravelyIll(this);
    }

    public long getIllSince() {
        return illness.getIllSince();
    }

    public int getDaysIll(long time) {
        return illness.getDaysIll(time);
    }

    public void fallIll(int count, long illSince) {
        illness.fallIll(this, count, illSince);
    }

    public boolean tend(int count, long time) {
        return illness.tend(this, count, time);
    }

    public boolean tend(int count, long lastTendedDay, @Nullable UUID id) {
        return illness.tend(this, count, lastTendedDay, id);
    }

    public int getTendedToday(long time) {
        return illness.getTendedToday(time);
    }

    public boolean alreadyCalled(UUID id, long time) {
        return illness.alreadyCalled(id, time);
    }

    public void recover() {
        illness.recover(this);
    }

    public void mend(int count) {
        illness.mend(this, count);
    }

    public boolean worsen(int count) {
        return illness.worsen(this, count);
    }

    public int constitution() {
        return illness.constitution(this);
    }

    public boolean canCatchSomething(long time) {
        return illness.canCatchSomething(this, time);
    }

    public static int remedyValue(ItemStack stack) {
        return ResidentIllness.remedyValue(stack);
    }

    public boolean mountOnCooldown() {
        return mobility.mountOnCooldown(this);
    }

    public void pauseMounting(int count) {
        mobility.pauseMounting(this, count);
    }

    public void showTool(boolean visible) {
        if (visible) {
            if (this.hasTool()) {
                this.setItemInHand(InteractionHand.MAIN_HAND, this.getTool());
            }
        } else {
            this.setItemInHand(
                    InteractionHand.MAIN_HAND, this.hasTool() ? this.getTool() : ItemStack.EMPTY);
        }
    }

    public int getGrowth() {
        return progress.getGrowth();
    }

    public @Nullable UUID getMasterId() {
        return progress.getMasterId();
    }

    public @Nullable Profession getApprenticeTrade() {
        return progress.getApprenticeTrade();
    }

    public int getApprenticeTicks() {
        return progress.getApprenticeTicks();
    }

    public boolean isTimeServed() {
        return progress.isTimeServed(this);
    }

    public void apprenticeTo(UUID masterId, Profession apprenticeTrade) {
        progress.apprenticeTo(masterId, apprenticeTrade);
    }

    public void learnTrade(int count) {
        progress.learnTrade(count);
    }

    public void forgetApprenticeship() {
        progress.forgetApprenticeship();
    }

    public boolean hasRoomFor(Profession profession) {
        return progress.hasRoomFor(this, profession);
    }

    public float workSpeed() {
        return progress.workSpeed(this);
    }

    public float bonusChance(Stat stat) {
        return progress.bonusChance(this, stat);
    }

    public void addXp(int amount) {
        progress.addXp(this, amount);
    }

    /** Update base statistics after a change of profession, experience or skills. */
    public void applyStatsToAttributes() {
        ResidentAttributes.apply(this);
    }

    public void randomizeStats(RandomSource random) {
        for (Stat stat : Stat.values()) {
            this.setStat(stat, 3 + random.nextInt(6));
        }

        Profession profession = this.getProfession();
        this.setStat(profession.primary, this.getStat(profession.primary) + 2);
        this.setStat(profession.secondary, this.getStat(profession.secondary) + 1);
    }

    /** Initialize a newborn and link the child to both parents before refreshing attributes. */
    public void inheritFrom(TownsfolkEntity firstParent, TownsfolkEntity secondParent) {
        RandomSource random = this.getRandom();

        for (Stat stat : Stat.values()) {
            int amount = (firstParent.getBaseStat(stat) + secondParent.getBaseStat(stat)) / 2;
            this.setStat(stat, amount + random.nextInt(5) - 2);
        }

        this.setFemale(random.nextBoolean());
        this.setSkin(random.nextBoolean() ? firstParent.getSkin() : secondParent.getSkin());
        this.setFolkName(randomName(random, this.isFemale()));
        TownsfolkEntity father = firstParent.isFemale() ? secondParent : firstParent;
        TownsfolkEntity mother = firstParent.isFemale() ? firstParent : secondParent;
        if (father.getSurname().isEmpty()) {
            father.setSurname(randomSurname(random));
        }

        this.setSurname(father.getSurname());
        family.setParents(father.getUUID(), mother.getUUID());
        father.addChild(this.getUUID());
        mother.addChild(this.getUUID());
        this.setBirthDay(Calendar.day(this.level()));
        this.setPersonality(
                random.nextFloat() < 0.5F
                        ? (random.nextBoolean()
                                ? firstParent.getPersonality()
                                : secondParent.getPersonality())
                        : Personality.random(random));
        this.setHobby(
                random.nextFloat() < 0.4F
                        ? (random.nextBoolean() ? firstParent.getHobby() : secondParent.getHobby())
                        : Hobby.random(random));
        this.setChild(true);
        progress.newborn(this);
        this.happiness = 80;
        this.hunger = 90;
        this.applyStatsToAttributes();
        this.setHealth(this.getMaxHealth());
    }

    public static String randomName(RandomSource random, boolean female) {
        return RussianNames.first(random, female);
    }

    public @Nullable UUID getVillageId() {
        return this.villageId;
    }

    /**
     * Transfers membership in the dimension resident index. A null ID detaches the resident from
     * the town.
     */
    public void setVillageId(@Nullable UUID villageId) {
        UUID previous = this.villageId;
        this.villageCacheTick = -1L;
        if (this.villageId != null && !this.villageId.equals(villageId)) {
            Village village = this.getVillage();
            if (village != null) {
                village.sickLeave.leaving(this);
                ProfessionBuildings.releaseShop(this);
                Hospital.release(this);
                JailCells.release(this);
                village.removeResident(this.getUUID());
            }

            this.homeBed = null;
        }

        this.villageId = villageId;
        // Releasing the old home above may have repopulated this tick's lookup.
        this.villageCacheTick = -1L;
        this.villageCache = null;
        if (!java.util.Objects.equals(previous, villageId)
                && this.level() instanceof ServerLevel level
                && level.getEntity(this.getUUID()) == this) {
            VillageManager manager = VillageManager.get(level);
            manager.untrackResident(this, previous);
            manager.trackResident(this);
        }
    }

    public @Nullable Village getVillage() {
        if (this.villageId != null && this.level() instanceof ServerLevel level) {
            long villageCacheTick = level.getGameTime();
            if (this.villageCacheTick == villageCacheTick) {
                return this.villageCache;
            }

            this.villageCacheTick = villageCacheTick;
            this.villageCache = VillageManager.get(level).byId(this.villageId);
            return this.villageCache;
        } else {
            return null;
        }
    }

    public boolean isResident() {
        return this.getProfession().isResidentRole() && this.villageId != null;
    }

    public @Nullable BlockPos getHomeBed() {
        return this.homeBed;
    }

    public void setHomeBed(@Nullable BlockPos homeBed) {
        this.homeBed = homeBed;
    }

    public boolean hasHome() {
        return this.homeBed != null;
    }

    public boolean canBreedNow(long time) {
        return !this.isChild()
                && this.isMarried()
                && this.getProfession() != Profession.GUARD
                && family.readyAt(time)
                && !this.isHungry()
                && this.happiness > 45;
    }

    public void setBreedCooldown(long breedCooldown) {
        family.startCooldown(breedCooldown, getRandom());
    }

    public String getExplorerFrom() {
        return journey.getExplorerFrom();
    }

    public void setExplorerFrom(String explorerFrom) {
        journey.setExplorerFrom(explorerFrom);
    }

    public long getLastExpeditionDay() {
        return journey.getLastExpeditionDay();
    }

    public void setLastExpeditionDay(long lastExpeditionDay) {
        journey.setLastExpeditionDay(lastExpeditionDay);
    }

    public @Nullable UUID getCaravanId() {
        return journey.getCaravanId();
    }

    public void setCaravanId(@Nullable UUID caravanId) {
        journey.setCaravanId(caravanId);
    }

    public List<UUID> getPackAnimals() {
        return journey.getPackAnimals();
    }

    public void setVisitTarget(@Nullable UUID visitVillageId, int visitTimer) {
        journey.setVisitTarget(visitVillageId, visitTimer);
    }

    /**
     * Use the visitor departure route immediately and prevent recruitment back into the sentencing
     * town.
     */
    public void leaveInExile(UUID formerTown) {
        getPersistentData().putUUID(EXILED_FROM, formerTown);
        setVillageId(null);
        setProfession(Profession.VISITOR);
        setVisitTarget(formerTown, 0);
        journey.depart();
    }

    /** Exile prevents the visitor from rejoining the sentencing village. */
    public boolean isExiledFrom(UUID town) {
        return getPersistentData().hasUUID(EXILED_FROM)
                && town.equals(getPersistentData().getUUID(EXILED_FROM));
    }

    public @Nullable UUID getVisitVillageId() {
        return journey.getVisitVillageId();
    }

    public boolean isLeaving() {
        return journey.isLeaving();
    }

    public int getVisitTimer() {
        return journey.getVisitTimer();
    }

    public ItemStack getTool() {
        return this.tool;
    }

    public void setTool(ItemStack tool) {
        ItemStack tool2 = tool == null ? ItemStack.EMPTY : tool;
        if (!tool2.isEmpty() && !this.tool.isEmpty() && this.tool != tool2) {
            ItemStack tool3 = this.tool;
            this.tool = ItemStack.EMPTY;
            ItemStack stack = this.addToInventory(tool3);
            if (!stack.isEmpty() && !this.level().isClientSide) {
                this.spawnAtLocation(stack);
            }
        }

        this.tool = tool2;
        if (!this.level().isClientSide) {
            this.setItemSlot(
                    EquipmentSlot.MAINHAND, this.tool.isEmpty() ? ItemStack.EMPTY : this.tool);
            this.setDropChance(EquipmentSlot.MAINHAND, 0.0F);
        }
    }

    public boolean hasTool() {
        return !this.tool.isEmpty();
    }

    public boolean damageTool() {
        if (this.tool.isEmpty()) {
            return false;
        } else if (!this.tool.isDamageableItem()) {
            return true;
        } else {
            this.tool.setDamageValue(this.tool.getDamageValue() + 1);
            if (this.tool.getDamageValue() >= this.tool.getMaxDamage()) {
                this.tool = ItemStack.EMPTY;
                this.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
                this.playSound(SoundEvents.ITEM_BREAK, 0.8F, 1.0F);
                return false;
            } else {
                return true;
            }
        }
    }

    public Thought getThought() {
        return Thought.byOrdinal(this.entityData.get(DATA_THOUGHT));
    }

    public void think(Thought thought, int thoughtTimer) {
        if (thought != Thought.NONE) {
            if (this.thought == Thought.NONE
                    || this.thoughtTimer <= 0
                    || thought.priority() <= this.thought.priority()) {
                this.thought = thought;
                this.thoughtTimer = thoughtTimer;
                if (this.entityData.get(DATA_THOUGHT) != thought.ordinal()) {
                    this.entityData.set(DATA_THOUGHT, thought.ordinal());
                }
            }
        }
    }

    public void clearThought(Thought thought) {
        if (this.thought == thought) {
            this.thought = Thought.NONE;
            this.thoughtTimer = 0;
            this.entityData.set(DATA_THOUGHT, 0);
        }
    }

    public boolean isBlessed() {
        return this.blessTimer > 0 && this.blessBonus > 0;
    }

    public int blessBonus() {
        return this.isBlessed() ? this.blessBonus : 0;
    }

    public int blessTicksLeft() {
        return Math.max(0, this.blessTimer);
    }

    public void bless(int count, int quantity) {
        this.blessBonus = Math.max(this.blessBonus, count);
        this.blessTimer = Math.max(this.blessTimer, quantity);
        this.applyStatsToAttributes();
        this.updateBlessSpeed();
        this.think(Thought.BLESSED, 100);
    }

    private void updateBlessSpeed() {
        AttributeInstance attribute = this.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attribute != null) {
            boolean isBlessed = this.isBlessed();
            if (isBlessed && !this.blessSpeedApplied) {
                attribute.addTransientModifier(
                        new AttributeModifier(BLESS_SPEED, 0.25, Operation.ADD_MULTIPLIED_BASE));
                this.blessSpeedApplied = true;
            } else if (!isBlessed && this.blessSpeedApplied) {
                attribute.removeModifier(BLESS_SPEED);
                this.blessSpeedApplied = false;
            }
        }
    }

    public boolean study(int count) {
        return progress.study(this, count);
    }

    public int getStudyProgress() {
        return progress.getStudyProgress();
    }

    public int studyCost() {
        return progress.studyCost(this);
    }

    public int getPurse() {
        return wallet.getPurse();
    }

    public void clearPurse() {
        wallet.clearPurse();
    }

    public void forget(UUID id) {
        relationships.forget(id);
    }

    public int regard(UUID id) {
        return relationships.regard(id);
    }

    public void addRegard(UUID id, int count) {
        relationships.addRegard(this, id, count);
    }

    public Component regardWord(UUID id) {
        return relationships.regardWord(this, id);
    }

    public List<Component> getMemories() {
        return relationships.getMemories();
    }

    public void remember(Component message) {
        relationships.remember(message);
    }

    public void noteConversation(Player player) {
        relationships.noteConversation(this, player);
    }

    public boolean inRecentScene() {
        return relationships.inRecentScene(this);
    }

    public void noteScene() {
        relationships.noteScene(this);
    }

    public long getLastGiftDay() {
        return relationships.getLastGiftDay();
    }

    public void setLastGiftDay(long lastGiftDay) {
        relationships.setLastGiftDay(lastGiftDay);
    }

    public @Nullable Component giveKeepsake(ServerPlayer player) {
        return relationships.giveKeepsake(this, player);
    }

    public void dieOfOldAge() {
        if (!this.level().isClientSide && this.isAlive()) {
            this.diedOfOldAge = true;
            if (!this.hurt(this.level().damageSources().genericKill(), Float.MAX_VALUE)) {
                this.diedOfOldAge = false;
            }
        }
    }

    public int getEarnedToday() {
        return wallet.getEarnedToday();
    }

    public void clearEarnedToday() {
        wallet.clearEarnedToday();
    }

    public void earn(int amount) {
        wallet.earn(this, amount);
    }

    public void credit(int amount) {
        wallet.credit(amount);
    }

    public boolean receivedAlmsToday() {
        return wallet.receivedAlmsToday(this);
    }

    public boolean needsAlms() {
        return wallet.needsAlms(this);
    }

    public void receiveAlms(int count) {
        wallet.receiveAlms(this, count);
    }

    public boolean canAfford(int count) {
        return wallet.canAfford(this, count);
    }

    public int spendable() {
        return wallet.spendable(this);
    }

    public int spend(int amount) {
        return wallet.spend(this, amount);
    }

    public boolean inDebt() {
        return wallet.inDebt();
    }

    public @Nullable UUID getPetId() {
        return this.petId;
    }

    public void setPetId(@Nullable UUID petId) {
        this.petId = petId;
    }

    public boolean hasPet() {
        return this.petId != null;
    }

    public @Nullable UUID getMountId() {
        return this.mountId;
    }

    public void setMountId(@Nullable UUID mountId) {
        this.mountId = mountId;
    }

    public @Nullable Entity lookup(UUID id) {
        if (id != null && this.level() instanceof ServerLevel level) {
            Entity entity = level.getEntity(id);
            return entity != null && entity.isAlive() ? entity : null;
        } else {
            return null;
        }
    }

    public @Nullable BlockPos getClaimedTree() {
        return this.claimedTree;
    }

    public void setClaimedTree(@Nullable BlockPos claimedTree) {
        this.claimedTree = claimedTree;
    }

    public @Nullable UUID getClaimedAnimal() {
        return this.claimedAnimal;
    }

    public void setClaimedAnimal(@Nullable UUID claimedAnimal) {
        this.claimedAnimal = claimedAnimal;
    }

    public @Nullable BlockPos getClaimedSeat() {
        return this.claimedSeat;
    }

    public void setClaimedSeat(@Nullable BlockPos claimedSeat) {
        this.claimedSeat = claimedSeat;
    }

    public boolean animalTaken(Entity entity) {
        Village village = this.getVillage();
        if (village == null) {
            return false;
        }

        UUID animalId = entity.getUUID();

        for (TownsfolkEntity resident : village.residents()) {
            if (resident != this && animalId.equals(resident.getClaimedAnimal())) {
                return true;
            }
        }

        return false;
    }

    public boolean isTagIt() {
        return this.tagIt;
    }

    public void setTagIt(boolean tagIt) {
        this.tagIt = tagIt;
    }

    public @Nullable BlockPos getPost() {
        return this.postPos;
    }

    public void setPost(@Nullable BlockPos postPos) {
        this.postPos = postPos;
    }

    public boolean isChatting() {
        return this.chatTimer > 0 && this.chatPartner != null;
    }

    public @Nullable UUID getChatPartner() {
        return this.chatPartner;
    }

    public void setChat(@Nullable UUID chatPartner, int chatTimer) {
        this.chatPartner = chatPartner;
        this.chatTimer = chatTimer;
        if (chatPartner == null) {
            this.chatCooldown = 400 + this.getRandom().nextInt(600);
        }
    }

    public void attendTo(UUID attendingPlayer, int count) {
        this.attendingPlayer = attendingPlayer;
        this.attendTimer = Math.max(this.attendTimer, count);
    }

    public boolean isAttending() {
        return this.attendTimer > 0 && this.attendingPlayer != null;
    }

    public @Nullable UUID getAttendingPlayer() {
        return this.attendingPlayer;
    }

    public void stopAttending() {
        this.attendingPlayer = null;
        this.attendTimer = 0;
    }

    public boolean resents(UUID id) {
        if (this.regard(id) >= 15) {
            return false;
        }

        Village village = this.getVillage();
        return village != null && village.notoriety >= 25;
    }

    public boolean canStartChat() {
        return this.chatCooldown <= 0 && !this.isChatting() && !this.isSleeping();
    }

    public int friendship(UUID id) {
        return relationships.friendship(id);
    }

    public void addFriendship(UUID id, int count) {
        relationships.addFriendship(this, id, count);
    }

    public Component getServiceStatus() {
        return this.entityData.get(DATA_SERVICES);
    }

    public String getRoutineData() {
        return this.entityData.get(DATA_ROUTINE);
    }

    public Component getLodging() {
        return this.entityData.get(DATA_LODGING);
    }

    public Component getActivity() {
        return this.entityData.get(DATA_ACTIVITY);
    }

    public String getInventoryData() {
        return this.entityData.get(DATA_INVENTORY);
    }

    private void syncInventory() {
        String text = ResidentSupplies.snapshot(this);
        if (!text.equals(entityData.get(DATA_INVENTORY))) entityData.set(DATA_INVENTORY, text);
    }

    public boolean withinBeat(Entity entity) {
        if (this.isSworn()) {
            Player playerByUUID =
                    this.level().getPlayerByUUID(Objects.requireNonNull(this.getSwornTo()));
            return playerByUUID == null
                    ? this.distanceToSqr(entity) < 144.0
                    : playerByUUID.distanceToSqr(entity) < 400.0
                            && playerByUUID.distanceToSqr(this) < 784.0;
        }

        if (this.isWalkingHome()) {
            return this.distanceToSqr(entity) < 144.0;
        }

        Village village = this.getVillage();
        if (village == null) {
            return this.distanceToSqr(entity) < 576.0;
        }

        BlockPos position = entity.blockPosition();
        if (village.isInside(position)) return true;

        for (Building building : village.buildings.values()) {
            BoundingBox bounds = building.bounds;
            int count =
                    Math.max(
                            0,
                            Math.max(
                                    bounds.minX() - position.getX(),
                                    position.getX() - bounds.maxX()));
            int quantity =
                    Math.max(
                            0,
                            Math.max(
                                    bounds.minZ() - position.getZ(),
                                    position.getZ() - bounds.maxZ()));
            if (count <= 16 && quantity <= 16) {
                return true;
            }
        }

        return false;
    }

    // Walking goals inspect the resident's door and route state even while mounted.
    // Riding goals explicitly drive the horse through horse.getNavigation().
    @Override
    public PathNavigation getNavigation() {
        return this.navigation;
    }

    @Override
    protected PathNavigation createNavigation(Level level) {
        return new RoadPathNavigation(this, level);
    }

    @Override
    protected void registerGoals() {
        ResidentGoals.install(this, goalSelector, targetSelector, navigation);
    }

    private int hungerInterval() {
        return 1600 + this.getStat(Stat.VITALITY) * 40;
    }

    public int dailyNutrition() {
        return Math.ceilDiv(24000, this.hungerInterval());
    }

    private boolean trackingInterrupted;
    private boolean firstServerTick = true;

    public void trackingEnded() {
        trackingInterrupted = true;
    }

    @Override
    public void tick() {
        trackAfterLoad();
        super.tick();
        if (!this.level().isClientSide) {
            long gameTime = this.level().getGameTime();
            // Stable across saves. Calendar events and payroll keep the world clock.
            long personalTick = gameTime + (this.getUUID().getLeastSignificantBits() & 0x7fffL);
            if (personalTick % 10 == 0
                    && this.getProfession() == Profession.GUARD
                    && this.getVillage() != null
                    && this.level() instanceof ServerLevel level)
                this.getVillage().watch.coordinate(this, level);
            if (gameTime % 20 == 0 && this.getVillage() != null) {
                VenueBehavior.tick(this);
                this.getVillage().payroll.tick(this);
                this.getVillage().sickLeave.pay(this);
            }
            if ((personalTick + 11) % 100 == 0
                    && !shop.serving()
                    && !this.services.counter.isEmpty()
                    && this.level() instanceof ServerLevel level)
                shop.returnCounterStock(this, level);
            int count = this.hungerInterval();
            if (personalTick % count == 0L && this.hunger > 0) {
                this.hunger--;
            }

            if (gameTime % 5L == 0L) {
                mobility.updatePathBoost(this);
            }

            if (personalTick % 200L == 0L) {
                happiness = mood.adjustedHappiness(this, happiness);
            }

            if ((gameTime + this.getId() * 7L) % 60L == 0L) {
                relationships.noticePlayer(this);
            }

            if (gameTime % 200L == 0L && this.isResident()) {
                Village village = this.getVillage();
                if (village != null) {
                    village.seenDay.put(this.getUUID(), Calendar.day(this.level()));
                }
            }

            if (Math.floorMod(gameTime + this.getId(), 100L) == 0L) {
                this.checkHome();
            }

            if ((personalTick + 29) % 100L == 0L) {
                this.refreshFamilyData();
                if (this.isUnderArrest()
                        && !(this.lookup(this.getArrestingGuard())
                                        instanceof TownsfolkEntity resident
                                && (resident.getProfession() == Profession.GUARD
                                        || resident.getProfession() == Profession.JAILER)
                                && !(resident.distanceToSqr(this) > 1600.0))) {
                    this.setArrestingGuard(null);
                }
            }

            progress.advanceGrowth(this);

            journey.tick(this, gameTime);

            if (this.thoughtTimer > 0 && --this.thoughtTimer <= 0) {
                this.thought = Thought.NONE;
                this.entityData.set(DATA_THOUGHT, 0);
            }

            tickBlessing(gameTime);

            if (this.heldGate != null && this.tickCount - this.gateHeldAt > 100) {
                this.closeHeldGate();
            }

            if ((personalTick + 7) % 40L == 0L) {
                mood.updateAmbientThought(this);
            }

            if (gameTime % 20L == 0L) {
                ResidentCompanions.tick(this, gameTime);
                wallet.trackPoverty(this);
                if (this.getProfession() == Profession.GUARD
                        && this.getTarget() != null
                        && (!this.withinBeat(this.getTarget())
                                || !this.withinBeat(this)
                                || this.getTarget() instanceof Creeper
                                        && !GuardKit.canShoot(this))) {
                    this.setTarget(null);
                    this.getNavigation().stop();
                }
            }

            mobility.tick(this, gameTime);
            tickConversation(gameTime);

            syncResident();

            tickNutrition(gameTime);
        }
    }

    private void trackAfterLoad() {
        // A section can return to visibility before its pending unload completes.
        // In that case the same entity resumes ticking without another join event.
        if ((firstServerTick || trackingInterrupted) && this.level() instanceof ServerLevel level) {
            var manager = VillageManager.get(level);
            if (trackingInterrupted) manager.trackResident(this);
            firstServerTick = trackingInterrupted = false;
            var town = manager.byId(this.getVillageId());
            if (town != null) {
                town.hiring.joined(level, this);
                town.shifts.joined(level, town, this);
            }
        }
    }

    private void tickBlessing(long gameTime) {
        if (this.blessTimer > 0) {
            this.blessTimer--;
            if (gameTime % 100L == 0L) {
                this.addHappiness(1);
            }

            if (this.blessTimer % 20 == 0 && this.level() instanceof ServerLevel server) {
                server.sendParticles(
                        ParticleTypes.END_ROD,
                        this.getX(),
                        this.getY() + 1.9,
                        this.getZ(),
                        1,
                        0.28,
                        0.2,
                        0.28,
                        0.0);
            }

            if (this.blessTimer == 0) {
                this.blessBonus = 0;
                this.applyStatsToAttributes();
                this.updateBlessSpeed();
            }
        }
    }

    private void tickConversation(long gameTime) {
        if (Math.floorMod(gameTime + getId(), 120L) == 0) EverydayGoal.greet(this);
        if (this.getAction() == TownsfolkEntity.Action.CHAT && !this.isChatting()) {
            this.setAction(TownsfolkEntity.Action.IDLE);
        }

        if (this.chatCooldown > 0) {
            this.chatCooldown--;
        }

        if (this.chatTimer > 0 && --this.chatTimer <= 0) {
            this.setChat(null, 0);
        }

        if (this.attendTimer > 0 && --this.attendTimer <= 0) {
            this.stopAttending();
        }
    }

    /**
     * Publish the information screen once per second, keeping path status and inventory in sync.
     */
    private void syncResident() {
        if (++this.infoTimer >= 20) {
            this.infoTimer = 0;
            if (this.activeRoute() != null) clearBlockedRouteStatus();
            this.syncInfo();
            this.syncInventory();
            if (this.getProfession() == Profession.MAYOR) {
                this.refreshVillageSettings();
            }

            this.refreshActivity();
            this.patientRecord.sync(this);
            this.entityData.set(DATA_LODGING, ResidentRoutine.lodging(this));
            this.entityData.set(DATA_ROUTINE, ResidentRoutine.personalPlan(this).toString());
            this.entityData.set(DATA_SERVICES, ServiceReport.status(this));
        }
    }

    private void tickNutrition(long gameTime) {
        if (this.isSworn() && this.isHungry() && gameTime % 40L == 0L) {
            this.takeRations();
        }

        if (this.hunger == 0 && gameTime % 100L == 0L) {
            this.addHappiness(-1);
            if (this.getHealth() > 4.0F) {
                this.hurt(this.damageSources().starve(), 1.0F);
            }
        }

        if (this.starvationDamage > 0 && !this.isHungry() && gameTime % 160L == 0L) {
            this.heal(Math.min(1.0F, this.starvationDamage));
        }

        if (this.isSworn()
                && gameTime % 100L == 0L
                && this.getHealth() < this.getMaxHealth()
                && !this.isHungry()) {
            this.heal(1.0F);
        }
    }

    @Override
    public void push(Entity other) {
        if (other instanceof TownsfolkEntity resident) {
            // Pushing is reciprocal. A resident who has just finished a delivery in a
            // doorway may no longer have a path, but the next person still needs to pass.
            if (((RoadPathNavigation) this.getNavigation()).interactionDoor() != null
                    || ((RoadPathNavigation) resident.getNavigation()).interactionDoor() != null)
                return;
        }
        super.push(other);
    }

    public boolean isOnPath() {
        return mobility.isOnPath();
    }

    public void refreshHome() {
        if (!this.level().isClientSide) {
            this.checkHome();
        }
    }

    private void checkHome() {
        Village village = getVillage();
        ResidentHousing.checkHome(this, village);
        if (village != null && getProfession().isResidentRole()) {
            entityData.set(DATA_VILLAGE_NAME, village.name);
        }
    }

    private void refreshActivity() {
        ResidentHousing.refreshBedStatus(this);
        if (getWorkStatus().equals(Text.t("village.sleep.going_home"))
                && (isSleeping() || activeRoute() == null || !activeGoal(SleepGoal.class)))
            setWorkStatus(Component.empty());
        if (getWorkStatus().equals(Text.t("village.work.rerouting"))
                && this.goalSelector.getAvailableGoals().stream()
                        .noneMatch(
                                goal ->
                                        goal.isRunning()
                                                && goal.getGoal() instanceof TownsfolkGoal trip
                                                && trip.isReplanning()))
            setWorkStatus(Component.empty());
        this.entityData.set(DATA_ACTIVITY, this.describeActivity());
    }

    public Component describeActivity() {
        if (this.isSleeping()) {
            return Text.t("text.townsfolk.townsfolkentity.sleeping.dd43b5");
        } else if (getAction() == Action.EAT) {
            return Text.t("village.activity.eating");
        } else if (this.isChatting()) {
            return Text.t("text.townsfolk.townsfolkentity.chatting.c39dc2");
        } else if (this.isWorking()) {
            return Text.t(
                    "text.townsfolk.townsfolkentity.s_at_work.ae3035",
                    this.getProfession().displayName(this.isFemale()));
        } else {
            Schedule.Activity phase = ResidentRoutine.phase(this);
            if (activeRoute() != null) {
                if (activeGoal(SleepGoal.class)) return Text.t("village.sleep.going_home");
                if (activeGoal(GuardPatrolGoal.class)) return Text.t("village.work.guard_patrol");
                if (activeGoal(AbstractWorkGoal.class) || activeGoal(DutyGoal.class))
                    return Text.t("text.townsfolk.townsfolkentity.heading_to_work.e67b53");
                return Text.t("village.activity.moving");
            }
            if (phase == Schedule.Activity.LEISURE && ResidentRoutine.dayOff(this))
                return Text.t("village.life.rest");
            if (getWorkState() == WorkState.DUTY) return WorkState.DUTY.label();
            if (phase == Schedule.Activity.SLEEP
                    || phase == Schedule.Activity.WORK && getProfession().isWorker())
                return Text.t("village.activity.waiting");
            if (isChild() && activeGoal(AttendSchoolGoal.class))
                return Text.t("text.townsfolk.townsfolkentity.at_school.aa3cad");
            return phase == Schedule.Activity.WORK ? WorkState.IDLE.label() : phase.displayName;
        }
    }

    private void syncInfo() {
        StringBuilder stringBuilder = new StringBuilder();

        for (Stat stat : Stat.values()) {
            stringBuilder.append(this.getStat(stat)).append(',');
        }

        stringBuilder
                .append(getLevel())
                .append(',')
                .append(getXp())
                .append(',')
                .append(xpForLevel(getLevel()))
                .append(',')
                .append(this.hunger)
                .append(',')
                .append(this.happiness)
                .append(',')
                .append(this.hasHome() ? 1 : 0)
                .append(',')
                .append(
                        this.getProfession().isWorker()
                                        && this.getVillage() != null
                                        && !this.getVillage()
                                                .workplaces(this.getProfession())
                                                .isEmpty()
                                ? 1
                                : 0)
                .append(',')
                .append(this.blessBonus())
                .append(',')
                .append(this.blessTimer / 20)
                .append(',')
                .append(getStudyProgress())
                .append(',')
                .append(this.studyCost())
                .append(',')
                .append(getPurse())
                .append(',')
                .append(getEarnedToday())
                .append(',')
                .append(getKills())
                .append(',')
                .append(this.swornTo != null ? 1 : 0)
                .append(',')
                .append(this.getSickness())
                .append(',')
                .append(this.services.hospitalBed == null ? 0 : 1);
        var text = stringBuilder.toString();
        if (!text.equals(this.entityData.get(DATA_INFO))) {
            this.entityData.set(DATA_INFO, text);
        }
    }

    public ItemStack addToInventory(ItemStack stack) {
        return ResidentSupplies.addToInventory(this, stack);
    }

    public boolean inventoryFull() {
        return ResidentSupplies.inventoryFull(this);
    }

    public int inventoryCount() {
        return ResidentSupplies.inventoryCount(this);
    }

    public boolean inventoryEmpty() {
        return ResidentSupplies.inventoryEmpty(this);
    }

    public ItemStack takeFromInventory(Predicate<ItemStack> matches, int count) {
        return ResidentSupplies.takeFromInventory(this, matches, count);
    }

    public boolean inventoryHas(Predicate<ItemStack> matches) {
        return ResidentSupplies.inventoryHas(this, matches);
    }

    public int rationCount() {
        return ResidentSupplies.rationCount(this);
    }

    public ItemStack buyMealAt(Village village, BlockPos chest, @Nullable Building shop) {
        return ResidentSupplies.buyMealAt(this, village, chest, shop);
    }

    public ItemStack buyAt(
            Village village,
            BlockPos chest,
            @Nullable Building shop,
            Predicate<ItemStack> item,
            int quantity,
            boolean personal,
            double reach) {
        return ResidentSupplies.buyAt(this, village, chest, shop, item, quantity, personal, reach);
    }

    public ItemStack buyFromStorage(
            Village village, Predicate<ItemStack> item, int quantity, boolean essential) {
        return ResidentSupplies.buyFromStorage(this, village, item, quantity, essential);
    }

    public ItemStack buyForTrade(Village village, Predicate<ItemStack> item, int quantity) {
        return ResidentSupplies.buyForTrade(this, village, item, quantity);
    }

    public void refundTrade(Village village, ItemStack stack) {
        ResidentSupplies.refundTrade(this, village, stack);
    }

    public boolean stocksWorkplace() {
        return ResidentSupplies.stocksWorkplace(this);
    }

    public boolean hasStockFor(Building building) {
        return ResidentSupplies.hasStockFor(this, building);
    }

    public boolean stockShop(Building building) {
        boolean changed = ResidentSupplies.stockShop(this, building);
        if (changed) syncInventory();
        return changed;
    }

    public void openShop(ServerPlayer player) {
        shop.openShop(this, player);
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        ItemStack itemInHand = player.getItemInHand(hand);
        Profession profession = this.getProfession();
        if (profession == Profession.VISITOR && itemInHand.is(Items.EMERALD)) {
            return this.level().isClientSide
                    ? InteractionResult.SUCCESS
                    : ResidentInteraction.tryRecruit(this, player, itemInHand);
        }
        return ResidentInteraction.interact(
                this, player, hand, itemInHand, profession, this::syncInventory);
    }

    @Override
    public void setTradingPlayer(@Nullable Player tradingPlayer) {
        shop.setTradingPlayer(this, tradingPlayer);
    }

    @Override
    public @Nullable Player getTradingPlayer() {
        return shop.getTradingPlayer();
    }

    @Override
    public MerchantOffers getOffers() {
        return shop.getOffers(this);
    }

    @Override
    public void overrideOffers(MerchantOffers offers) {
        shop.overrideOffers(offers);
    }

    @Override
    public void notifyTrade(MerchantOffer merchantOffer) {
        shop.notifyTrade(this, merchantOffer);
    }

    @Override
    public void notifyTradeUpdated(ItemStack stack) {}

    @Override
    public int getVillagerXp() {
        return 0;
    }

    @Override
    public void overrideXp(int count) {}

    @Override
    public boolean showProgressBar() {
        return false;
    }

    @Override
    public SoundEvent getNotifyTradeSound() {
        return SoundEvents.VILLAGER_YES;
    }

    @Override
    public boolean isClientSide() {
        return this.level().isClientSide;
    }

    /**
     * NeoForge marks this hook as override-only. The superclass applies vanilla spawn properties.
     */
    @Override
    @SuppressWarnings("deprecation") // Mob.finalizeSpawn is deprecated for external callers only.
    public SpawnGroupData finalizeSpawn(
            ServerLevelAccessor serverLevelAccessor,
            DifficultyInstance difficultyInstance,
            MobSpawnType mobSpawnType,
            @Nullable SpawnGroupData spawnGroupData) {
        RandomSource random = serverLevelAccessor.getRandom();
        this.setFemale(random.nextBoolean());
        this.setSkin(random.nextInt(4));
        this.setFolkName(randomName(random, this.isFemale()));
        if (this.getSurname().isEmpty()) {
            this.setSurname(randomSurname(random));
        }

        this.setPersonality(Personality.random(random));
        this.setHobby(Hobby.random(random));
        this.randomizeStats(random);
        this.applyStatsToAttributes();
        this.setHealth(this.getMaxHealth());
        this.registerGoals();
        return super.finalizeSpawn(
                serverLevelAccessor, difficultyInstance, mobSpawnType, spawnGroupData);
    }

    public void setHeldGate(@Nullable BlockPos heldGate) {
        this.heldGate = heldGate;
        this.gateHeldAt = this.tickCount;
    }

    @Override
    public Vec3 getVehicleAttachmentPoint(Entity entity) {
        Vec3 vehicleAttachmentPoint = super.getVehicleAttachmentPoint(entity);
        return entity instanceof AbstractHorse
                ? vehicleAttachmentPoint.add(0.0, TownsfolkConfig.saddleDrop(), 0.0)
                : vehicleAttachmentPoint;
    }

    @Override
    public void remove(RemovalReason removalReason) {
        if (!this.level().isClientSide) {
            if (this.level() instanceof ServerLevel level)
                VillageManager.discardResidentIndex(level, this);
            Village village = this.getVillage();
            if (village != null) {
                if (removalReason.shouldDestroy() && !village.onExpedition(this.getUUID()))
                    village.removeResident(this.getUUID());
                else village.noteResident(this);
            }
        }
        this.closeHeldGate();
        super.remove(removalReason);
    }

    private void closeHeldGate() {
        if (this.heldGate != null
                && !this.level().isClientSide
                && OpenGateGoal.closeIfClear(this, this.heldGate)) this.heldGate = null;
    }

    @Override
    public void die(DamageSource damageSource) {
        if (!this.level().isClientSide) {
            Hospital.release(this);
            JailCells.release(this);
            ProfessionBuildings.releaseShop(this);
            this.services.dropSupplies(this);
        }
        super.die(damageSource);
        if (!this.level().isClientSide && this.isDeadOrDying() && !this.deathRecorded) {
            this.deathRecorded = true;
            ResidentDeath.murdered(this, damageSource, wallet);
            shop.closeCounter(this);
            journey.releasePack(this);
            Village village = this.getVillage();
            if (village != null) {
                ResidentDeath.record(this, village, damageSource, diedOfOldAge);
            }

            ResidentSupplies.dropInventory(this);
            if (this.getProfession() == Profession.GUARD) {
                ResidentSupplies.dropIssuedKit(this);
            }
        }
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return this.isSleeping() ? null : SoundEvents.VILLAGER_AMBIENT;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource damageSource) {
        return SoundEvents.VILLAGER_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.VILLAGER_DEATH;
    }

    @Override
    public int getAmbientSoundInterval() {
        return 240;
    }

    /** Components share the original flat NBT compound so no migration is needed. */
    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.put("Services", this.services.save(this.registryAccess()));
        tag.putString("Profession", this.getProfession().key());
        tag.putBoolean("Female", this.isFemale());
        tag.putInt("Skin", this.getSkin());
        tag.putBoolean("Child", this.isChild());
        tag.putString("FolkName", this.getFolkName());
        tag.putInt("NamesVersion", 1);
        tag.putBoolean("ManualName", this.manualName);
        progress.save(this, tag);
        if (this.swornTo != null) {
            tag.putUUID("SwornTo", this.swornTo);
        }

        tag.putInt("SwornEra", this.swornEra);
        tag.putBoolean("WalkingHome", this.walkingHome);
        tag.putLong("HomeSince", this.homeSince);
        tag.putInt("Hunger", this.hunger);
        tag.putFloat("StarvationDamage", this.starvationDamage);
        tag.putInt("Happiness", this.happiness);
        illness.save(this, tag);
        if (this.heldGate != null) {
            tag.putLong("HeldGate", this.heldGate.asLong());
        }

        tag.putString("Surname", this.surname);
        tag.putBoolean("WeddingDress", this.inWeddingDress());
        tag.putLong("LastGathered", this.lastGatheredDay);
        tag.putString("Personality", this.personality.key());
        tag.putString("Hobby", this.hobby.key());
        tag.putInt("Decorations", this.decorations);
        tag.putLong("LastDecorated", this.lastDecoratedDay);
        tag.putLong("LastDonation", this.lastDonationDay);
        tag.putLong("LastRoom", this.lastRoomDay);
        justice.save(tag);

        if (this.favouritePlace != null) {
            tag.putLong("FavePlace", this.favouritePlace.asLong());
        }

        if (this.favouritePerson != null) {
            tag.putUUID("FavePerson", this.favouritePerson);
            tag.putString("FavePersonName", this.favouritePersonName);
        }

        family.save(tag);
        if (this.villageId != null) {
            tag.putUUID("Village", this.villageId);
        }

        if (this.homeBed != null) {
            tag.put("HomeBed", NbtUtils.writeBlockPos(this.homeBed));
        }

        wallet.save(tag);
        tag.putInt("BlessBonus", this.blessBonus);
        tag.putInt("BlessTimer", this.blessTimer);
        if (this.postPos != null) {
            tag.put("Post", NbtUtils.writeBlockPos(this.postPos));
        }

        if (this.petId != null) {
            tag.putUUID("Pet", this.petId);
        }

        if (this.mountId != null) {
            tag.putUUID("Mount", this.mountId);
        }

        journey.save(tag);
        if (this.caravanGuard) {
            tag.putBoolean("CaravanGuard", true);
        }
        tag.put("Inventory", this.inventory.createTag(this.registryAccess()));
        if (!this.tool.isEmpty()) {
            tag.put("Tool", this.tool.save(this.registryAccess()));
        }

        relationships.save(tag);
        shop.save(this, tag);
    }

    /** Restore profession and identity first, then rebuild AI once all components are loaded. */
    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.services.load(tag.getCompound("Services"), this.registryAccess());
        this.entityData.set(DATA_PROFESSION, Profession.byKey(tag.getString("Profession")).key());
        this.setFemale(tag.getBoolean("Female"));
        this.manualName = tag.getBoolean("ManualName");
        if (!tag.contains("NamesVersion") && !this.manualName) {
            if (this.getCustomName() != null
                    && !this.getCustomName().getString().equals(tag.getString("FolkName"))) {
                this.manualName = true;
                tag = tag.copy();
                tag.putString("FolkName", this.getCustomName().getString());
            } else {
                tag = tag.copy();
                tag.putString(
                        "FolkName",
                        RussianNames.migrateFirst(tag.getString("FolkName"), this.isFemale()));
                tag.putString("Surname", RussianNames.migrateSurname(tag.getString("Surname")));
                tag.putString(
                        "SpouseName",
                        RussianNames.migrateFirst(tag.getString("SpouseName"), !this.isFemale()));
            }
        }
        this.setSkin(tag.getInt("Skin"));
        this.setChild(tag.getBoolean("Child"));
        if (tag.contains("FolkName")) {
            this.setFolkName(tag.getString("FolkName"));
        }

        progress.load(tag);
        this.swornTo = tag.hasUUID("SwornTo") ? tag.getUUID("SwornTo") : null;
        this.swornEra = tag.getInt("SwornEra");
        this.walkingHome = tag.getBoolean("WalkingHome");
        this.homeSince =
                tag.contains("HomeSince") ? tag.getLong("HomeSince") : -4611686018427387904L;
        this.heldGate = tag.contains("HeldGate") ? BlockPos.of(tag.getLong("HeldGate")) : null;
        this.setSurname(tag.getString("Surname"));
        this.setWeddingDress(tag.getBoolean("WeddingDress"));
        illness.load(this, tag);
        this.lastGatheredDay =
                tag.contains("LastGathered") ? tag.getLong("LastGathered") : Long.MIN_VALUE;
        if (tag.contains("Personality")) {
            this.personality = Personality.byKey(tag.getString("Personality"));
        }

        if (tag.contains("Hobby")) {
            this.hobby = Hobby.byKey(tag.getString("Hobby"));
        }

        this.decorations = tag.getInt("Decorations");
        this.lastDecoratedDay =
                tag.contains("LastDecorated") ? tag.getLong("LastDecorated") : Long.MIN_VALUE;
        this.lastDonationDay =
                tag.contains("LastDonation") ? tag.getLong("LastDonation") : Long.MIN_VALUE;
        this.lastRoomDay = tag.contains("LastRoom") ? tag.getLong("LastRoom") : Long.MIN_VALUE;
        justice.load(tag);

        this.refreshRecord();
        this.favouritePlace =
                tag.contains("FavePlace") ? BlockPos.of(tag.getLong("FavePlace")) : null;
        this.favouritePerson = tag.hasUUID("FavePerson") ? tag.getUUID("FavePerson") : null;
        this.favouritePersonName = tag.getString("FavePersonName");
        this.refreshTraits();
        family.load(tag);
        this.refreshFamilyData();
        this.hunger = tag.contains("Hunger") ? Math.clamp(tag.getInt("Hunger"), 0, 100) : 80;
        this.starvationDamage = Math.max(0, tag.getFloat("StarvationDamage"));
        this.happiness = tag.getInt("Happiness");
        this.villageId = tag.hasUUID("Village") ? tag.getUUID("Village") : null;
        this.homeBed = NbtUtils.readBlockPos(tag, "HomeBed").orElse(null);
        wallet.load(tag);
        this.blessBonus = tag.getInt("BlessBonus");
        this.blessTimer = tag.getInt("BlessTimer");
        this.postPos =
                tag.contains("Post") ? NbtUtils.readBlockPos(tag, "Post").orElse(null) : null;
        this.petId = tag.hasUUID("Pet") ? tag.getUUID("Pet") : null;
        this.mountId = tag.hasUUID("Mount") ? tag.getUUID("Mount") : null;
        journey.load(tag);
        this.caravanGuard = tag.getBoolean("CaravanGuard");
        if (this.caravanGuard) {
            this.setCostume(98);
            this.setWorkStatus(Text.t("text.townsfolk.status.caravan_guard"));
        }

        journey.restoreExplorer(this, tag);
        if (tag.contains("Inventory")) {
            this.inventory.fromTag(tag.getList("Inventory", 10), this.registryAccess());
        }

        this.tool =
                tag.contains("Tool")
                        ? ItemStack.parse(this.registryAccess(), tag.getCompound("Tool"))
                                .orElse(ItemStack.EMPTY)
                        : ItemStack.EMPTY;
        if (!this.tool.isEmpty()) {
            this.setTool(this.tool);
        }

        relationships.load(tag);
        shop.load(this, tag);

        this.applyStatsToAttributes();
        if (!tag.contains("StarvationDamage")
                && this.hunger == 0
                && !this.isIll()
                && this.getLastHurtByMobTimestamp() == 0
                && this.getHealth() > 3.0F) {
            // Old saves only record hunger and HP. Starvation stopped dealing damage at 4 HP.
            this.starvationDamage = Math.max(0, this.getMaxHealth() - this.getHealth());
        }
        this.registerGoals();
        this.updateBlessSpeed();
    }

    public void refreshWorkAssignment() {
        this.assignmentChanged = true;
    }

    public boolean consumeAssignmentChange() {
        boolean changed = this.assignmentChanged;
        this.assignmentChanged = false;
        return changed;
    }

    private boolean assignmentChanged;

    public Provider registryProvider() {
        return this.registryAccess();
    }

    public enum Action {
        IDLE,
        WORK,
        EAT,
        CHAT,
        CRAFT,
        FISH,
        FLUTE,
        SIT,
        DRINK,
        STUDY,
        BLESS,
        DANCE;
    }
}

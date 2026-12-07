package com.eli.townsfolk.entity.ai.work;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.AbstractWorkGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;

/** Handles the artist's production routine during a staffed shift. */
public class ArtistWorkGoal extends AbstractWorkGoal {
    private static final WorkSupplies.Input PAINT =
            new WorkSupplies.Input(stack -> stack.getItem() instanceof DyeItem, 1);
    private static final List<Item> BANNERS =
            List.of(
                    Items.WHITE_BANNER,
                    Items.RED_BANNER,
                    Items.BLUE_BANNER,
                    Items.YELLOW_BANNER,
                    Items.GREEN_BANNER,
                    Items.PURPLE_BANNER,
                    Items.ORANGE_BANNER,
                    Items.LIGHT_BLUE_BANNER);

    private enum Craft {
        BANNER(Stat.INTELLIGENCE, PAINT, wool(6), WorkSupplies.Input.of(Items.STICK, 1)),
        PAINTING(Stat.CHARISMA, PAINT, wool(1), WorkSupplies.Input.of(Items.STICK, 8)),
        FRAME(
                Stat.AGILITY,
                WorkSupplies.Input.of(Items.STICK, 8),
                WorkSupplies.Input.of(Items.LEATHER, 1));

        final Stat stat;
        final List<WorkSupplies.Input> inputs;

        Craft(Stat stat, WorkSupplies.Input... inputs) {
            this.stat = stat;
            this.inputs = List.of(inputs);
        }
    }

    private Craft craft;

    public ArtistWorkGoal(TownsfolkEntity folk) {
        super(folk, Profession.ARTIST);
        this.depositThreshold = 6;
    }

    private static WorkSupplies.Input wool(int count) {
        return new WorkSupplies.Input(stack -> stack.is(ItemTags.WOOL), count);
    }

    @Override
    protected double reach() {
        return 2.5;
    }

    @Override
    protected int duration() {
        return 120;
    }

    @Override
    protected int xpPerAction() {
        return 9;
    }

    @Override
    protected Component idleReason() {
        return Text.t("text.townsfolk.artistworkgoal.nothing_to_make_anything_from.a1b26d");
    }

    @Override
    protected @Nullable BlockPos findTarget() {
        if (workplace == null) return null;
        for (Craft candidate : Craft.values()) {
            if (candidate.inputs.stream()
                    .allMatch(
                            input ->
                                    WorkSupplies.available(folk, workplace, input.matches())
                                            >= input.count())) {
                craft = candidate;
                if (!candidate.inputs.stream()
                        .allMatch(input -> WorkSupplies.obtain(folk, workplace, input)))
                    return null;
                return workplace.workstations.isEmpty()
                        ? workplace.insidePos()
                        : workplace.workstations.get(
                                folk.getRandom().nextInt(workplace.workstations.size()));
            }
        }
        // Restock pigments between orders, even when cloth or wood is still missing.
        if (WorkSupplies.count(folk.services.supplies, PAINT.matches()) < 4
                && WorkSupplies.available(folk, workplace, PAINT.matches()) > 0) {
            WorkSupplies.obtain(folk, workplace, new WorkSupplies.Input(PAINT.matches(), 4));
        }
        return null;
    }

    @Override
    protected void performAction(BlockPos at) {
        Item item =
                switch (craft) {
                    case BANNER -> BANNERS.get(folk.getRandom().nextInt(BANNERS.size()));
                    case PAINTING -> Items.PAINTING;
                    case FRAME -> Items.ITEM_FRAME;
                };
        ItemStack product =
                WorkSupplies.craft(
                        folk, workplace, craft.inputs, new ItemStack(item, 1 + bonus(craft.stat)));
        if (product.isEmpty()) return;
        WorkSupplies.product(folk, workplace, product);
        folk.addHappiness(1);
        playSound(SoundEvents.DYE_USE, 0.8F, 1.0F);
        level().sendParticles(
                        ParticleTypes.COMPOSTER,
                        at.getX() + .5,
                        at.getY() + 1.1,
                        at.getZ() + .5,
                        8,
                        .3,
                        .3,
                        .3,
                        .02);
    }
}

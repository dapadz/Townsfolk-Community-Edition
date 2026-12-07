# Townsfolk Community Edition artwork

[Documentation](../README.md) · [Русский](asset-guidelines.ru.md) · [Contributing](../../CONTRIBUTING.md)

Use the farm emblems and the in-game guide as visual references. Sample colours from existing game textures. [DrawHusbandryArt.rb](../../tools/DrawHusbandryArt.rb) contains the drawings, palettes and placement rules.

| Reference | Features to preserve |
| --- | --- |
| ![Cowshed](../../src/main/resources/assets/townsfolk/textures/item/emblem_cowshed.png) ![Pigsty](../../src/main/resources/assets/townsfolk/textures/item/emblem_pigsty.png) ![Cheese dairy](../../src/main/resources/assets/townsfolk/textures/item/emblem_cheese_dairy.png) | One prominent figure. Wooden planks, a dark frame, a light upper edge and four brass corners. |
| ![Cattle keeper](../../src/main/resources/assets/townsfolk/textures/item/contract_cattle_keeper.png) ![Cheesemaker](../../src/main/resources/assets/townsfolk/textures/item/contract_cheesemaker.png) | Warm parchment, a centred profession symbol, two lines below and a red seal on the right. |
| ![Guide](../../src/main/resources/assets/townsfolk/textures/item/wiki_book.png) | A standalone item has its own silhouette and a transparent background. |

## Drawing an icon

1. Start with a solid silhouette on a 16 × 16 grid. The shape should read without a label or background. At small sizes, a single grape bunch, wheat ear or hop cone works best.
2. Light comes from the upper left. Group shadows along the bottom and right. A shadow, base colour and light tone usually suffice for one material. Use highlights on metal, glass or a wet berry.
3. Keep the outline warm and dark. Ink and plum tones work well on dark grapes. Make crops and professions distinguishable by shape as well as colour.
4. Place pixels at whole coordinates. Use integer scaling and nearest-neighbour sampling. Check for translucent fringes, noise and stray pixels from adjacent atlas cells.

| Use | Current template colours, dark to light |
| --- | --- |
| Outline and grain | `#482716` · `#A44818` · `#E99724` · `#FFC43C` · `#FFE979` · `#FFF9C8` |
| Foliage | `#375429` · `#6B9B30` · `#A3C741` |
| Berries | `#271E34` · `#5A2448` · `#912E51` · `#BE3B61` · `#F57478` |
| Glass and cool metal | `#253144` · `#324860` · `#397C87` · `#61B7B3` · `#96D8CC` · `#CEEBE4` |

Use the palette as a guide to each material. Clothing, emblems and blocks can use different numbers of colours.

## Dimensions and templates

| Asset | Placement |
| --- | --- |
| Building emblem | Use `Pixels#emblem` on a 64 × 64 canvas. Draw the 16 × 16 symbol at 3× scale from (8, 7) and the shadow from (9, 10). |
| Contract | Use `Pixels#contract` on a 64 × 64 canvas. Draw the symbol at 2× scale from (16, 13). Match the motif of the corresponding building. |
| Book | Draw a 16 × 16 symbol at 4× scale. |
| Clothing | Use a 256 × 256 UV layout with three variants per profession. Keep one common detail visible from both front and back. Check the outfit on a moving resident. |
| Townsfolk plants | Anchor every stage to the soil. Distinguish sprouts, young shoots, flowers and ripe plants by silhouette. Show a cluster or cone when ripe. Crops provided by compatible mods keep their own graphics. |

## Visual checks

- Compare the previous image, the reference and the revision on light and dark backgrounds at 16, 32 and 64 pixels. Check an inventory slot, a framed emblem and a ledger list at two GUI scales.
- Inspect the frame and transparent edge of each contract and emblem. Check for pieces of adjacent images. Verify that `layer0` in the item model points to the revised PNG.
- Check all three clothing variants, back details, arm movement, UV seams and the silhouette at a distance. Compare neighbouring growth stages in the field.
- Review [VillageArtworkTest](../../src/test/java/com/eli/townsfolk/village/VillageArtworkTest.java) for standalone artwork and seed model checks.

## Tools

A normal build uses the checked-in assets. Run the tools from the repository root when editing artwork. The first three commands overwrite their respective files in `src/main/resources`. Review the changes before committing.

| Command | Output |
| --- | --- |
| `ruby tools/DrawHusbandryArt.rb` | Emblems, contracts, clothing and items. Other drawing modules load automatically. |
| `ruby tools/ParishModels.rb` | Gravestone models and block states |
| `node tools/VillageFurniture.mjs` | Furniture and textures. Requires Node.js 22 or newer. |
| `java -Djava.awt.headless=true tools/VillageArtReview.java` | Contact sheet at `build/harvest-art.png` |
| `python3 tools/preview_furniture.py` | Sample resource pack at `build/libs/townsfolk-furniture-preview.zip` |

[ModelResourcesTest](../../src/test/java/com/eli/townsfolk/resources/ModelResourcesTest.java) checks registered blocks and items against models, parent models and PNG references. Dynamic screen and entity textures also need an in-game check.

[Testing](testing.md) · [Source provenance and rights](provenance.md)

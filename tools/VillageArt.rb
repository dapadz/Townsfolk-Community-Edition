# frozen_string_literal: true

# Stable IDs, independent of enum ordinals or positions in an image atlas.
module VillageArt
  BUILDINGS = {
    courier_yard: :supply_wagon,
    town_hall: :hall, house_small: :cottage, house_medium: :house, house_large: :manor,
    farm: :grain, lumberyard: :log, butchery: :steak, mine: :crystal, tavern: :mug,
    storage: :chest, forge: :anvil, armoury: :mail, barracks: :shield, school: :slate,
    church: :church, guard_post: :tower, pet_pasture: :dog, stable: :horse, library: :school,
    kitchen: :pot, dock: :fish, cowshed: :cow, jail: :key, workshop: :brush,
    graveyard: :stone, hospital: :cross, herbalist_hut: :herb, apiary: :hive,
    tailor_shop: :coat, mill: :windmill, jewelry_shop: :gem, general_store: :stall,
    bank: :coin, vineyard: :grapes, fire_station: :flame, hunter_hut: :antlers,
    chicken_coop: :hen, park: :tree, tool_workshop: :tools, armorer_shop: :helm,
    brewery: :hop, flower_garden: :flower, guard_kitchen: :soup, bathhouse: :bath,
    sheepfold: :sheep, pigsty: :pig, rabbitry: :rabbit, goat_pen: :goat,
    cheese_dairy: :cheese, orchard: :apple, bakery: :loaf, winery: :winery,
    pub: :cask, wine_house: :goblet, family_inn: :stew, inn: :pillow, court: :scales, town_square: :fountain, apartment_block: :flats
  }.freeze

  ROLES = {
    church_attendant: :church, groundskeeper: :stone,
    courier: :parcel,
    farmer: :grain, lumberjack: :log, butcher: :steak, miner: :crystal, tavern_keeper: :mug,
    bard: :music, guard: :shield, chef: :pot, fisherman: :fish, teacher: :slate,
    blacksmith: :anvil, shepherd: :sheep, scholar: :school, priest: :bell,
    enchanter: :orb, tamer: :dog, artist: :brush, explorer: :compass, nurse: :cross,
    herbalist: :herb, beekeeper: :hive, tailor: :coat, miller: :windmill,
    jeweler: :gem, shopkeeper: :stall, carrier: :satchel, banker: :coin, jailer: :key,
    writer: :feather, winemaker: :winery, dairyman: :milk, firefighter: :flame, dancer: :ribbon,
    nanny: :bear, hunter: :antlers, poultry_keeper: :hen, toolmaker: :tools, armorer: :helm,
    brewer: :hop, gardener: :flower, apothecary: :potion, guard_cook: :soup, bath_attendant: :bath,
    cattle_keeper: :cow, swineherd: :pig, rabbit_keeper: :rabbit, goatherd: :goat,
    groom: :horse, cheesemaker: :cheese, baker: :loaf, vine_grower: :grapes, judge: :scales, bouncer: :badge
  }.freeze

  def self.item(name, pixels)
    # Keep existing model overrides and formatting if layer0 already points to this ID.
    target = "townsfolk:item/#{name}"
    path = "#{ROOT}/../models/item/#{name}.json"
    model = File.exist?(path) ? JSON.parse(File.read(path)) : { 'parent' => 'minecraft:item/generated' }
    texture = model['textures'] ||= {}
    if texture['layer0'] != target
      texture['layer0'] = target
      File.write(path, JSON.pretty_generate(model) + "\n")
    end
    pixels.write("item/#{name}")
  end

  def self.signs
    { emblem: BUILDINGS, contract: ROLES }.each do |template, motifs|
      raise "Repeated #{template} glyph" unless motifs.values.uniq.size == motifs.size
      motifs.each do |name, motif|
        pixels = Pixels.new(64)
        pixels.public_send(template, motif)
        item("#{template}_#{name}", pixels)
      end
    end
    book = Pixels.new(64)
    book.mark(0, 0, :wiki, 4)
    item(:wiki_book, book)
  end
end

# frozen_string_literal: true

# TownsfolkModel uses the same UV positions as the livestock uniforms.
# Palettes: outer fabric • undershirt • scarf/trim • trousers • leather.
# Each profession retains a recognizable signature across its three dyes.
class VillageGarment < Garment
  WARDROBE = {
    church_attendant: %i[robe 365661 d6ddd5 d4a04a 3d4851 594437],
    groundskeeper:    %i[field 464b44 b7ab83 768b58 49454e 543422],
    judge:          %i[robe      38263f f6e5c4 c79642 332939 522733],
    bouncer:        %i[waistcoat 353448 9f4544 e4b34d 342e36 603926],
    farmer:         %i[bib       bf8738 f3deaa 4b8040 47504a 684522],
    vine_grower:    %i[field     496434 d8c996 803452 4b4457 583820],
    winemaker:      %i[waistcoat 742942 e5cca1 c09953 4d3544 4c2b21],
    miller:         %i[bib       d8cbad 64788c b16735 565f6a 614435],
    baker:          %i[bib       f0dbaa 934e32 b43229 513d30 814c30],
    brewer:         %i[bib       83452a 55735c d37c34 3e4552 522e1b],
    poultry_keeper: %i[field     c97930 f0d895 b5402a 586448 634229],
    beekeeper:      %i[smock     e3d4aa b89861 ca8c27 77694b 6c462e],
    gardener:       %i[bib       60793d eedbbb a43250 635237 774934],
    dairyman:       %i[bib       e8e4d1 76a7a5 43788c 495a60 835631],
    shepherd:       %i[fleece    805640 bda370 e0cda0 61503d 493329],
    butcher:        %i[bib       a44a37 e5d4ba 522e20 484042 61311a],
    chef:           %i[tunic     e5dfc8 ddd5c4 b23633 4c4148 5a3927],
    tavern_keeper:  %i[waistcoat 8d4a2d ddbd87 507368 4f4235 483225],
    guard_cook:     %i[tunic     3f5671 d2d2b7 b95132 384554 593625],
    fisherman:      %i[field     356779 c4b599 b78333 3e5055 6e4532],
    lumberjack:     %i[field     974133 842e2a a58445 495360 60341e],
    miner:          %i[bib       504439 736659 e79927 434249 5e3829],
    blacksmith:     %i[bib       644030 525a64 d77735 313944 4c261c],
    armorer:        %i[mail      738a9f 3a475b c17e42 435266 633b26],
    toolmaker:      %i[bib       426368 c09969 b25932 454852 7f462c],
    guard:          %i[mail      385779 6c8194 b03a31 334254 4a362c],
    firefighter:    %i[mail      ab3628 623434 f7c350 36383f 392527],
    jailer:         %i[tunic     353c49 4e5963 967044 43413e 372827],
    scholar:        %i[robe      414c73 b1b3c9 dbbd87 3d324b 4e2d27],
    priest:         %i[robe      e6decb c8c3ab 844578 53445c 5e4331],
    enchanter:      %i[robe      583569 363151 649ebb 332b51 4a2941],
    teacher:        %i[waistcoat 426c5c e1d2b5 973f32 5a5040 614332],
    artist:         %i[bib       4f668e dddbb6 b15240 4a4442 75482d],
    jeweler:        %i[waistcoat 395576 c4a37a 4ab5aa 404053 4e2f26],
    tailor:         %i[waistcoat 287572 d9cbb1 b46e42 414a49 583220],
    banker:         %i[tunic     2e4944 abb193 d6a64c 313f45 493021],
    shopkeeper:     %i[waistcoat 84612f e3ce92 3b7961 655033 623825],
    nurse:          %i[smock     e5e5d8 88b9b1 a83037 45757b 584537],
    herbalist:      %i[field     427248 b6c699 9d653b 565339 71472d],
    apothecary:     %i[smock     2b6867 c8d4b8 b0739f 384957 5a3731],
    bath_attendant: %i[robe      6caaa6 eedaba f4e7cd 34596a 7a5433],
    bard:           %i[sash      853b4a ca995b e9bd5f 4d3e51 69442e],
    dancer:         %i[sash      ac3e63 844369 f4ae6c 594167 904442],
    nanny:          %i[bib       c0997d 8d6284 efcd90 795c53 6c4232],
    tamer:          %i[field     b06b39 7a5436 507972 635339 51311d],
    explorer:       %i[field     b4935e cbbb8f 785231 4d5b44 684027],
    courier:        %i[field     237872 e9ca91 f5ae36 374457 703a27],
    carrier:        %i[field     596584 c9b78c c1482c 4d4a4b 704329],
    writer:         %i[waistcoat 554367 bdb6ba c09356 42364a 4b342e],
    hunter:         %i[fleece    374e37 6f7442 925635 44532d 523521]
  }.freeze

  # Vary the linen under the apron independently of the trade's signature
  # motif. Long-distance recognition still comes from the tabard and trim.
  SHIRTS = {
    farmer: %w[d2a356 86a16b], vine_grower: %w[b87a77 9eac75],
    winemaker: %w[a79fbe b58a63], miller: %w[ac8463 729681],
    baker: %w[ddad61 778898], brewer: %w[cbb383 6a8196],
    poultry_keeper: %w[9ab2ab ce9273], gardener: %w[ac7793 b09359],
    dairyman: %w[849ac1 90a37d], butcher: %w[909e9f b99e7d],
    tavern_keeper: %w[a8846d 7f8e71], fisherman: %w[68899c 9a7451],
    blacksmith: %w[87715e 687760], miner: %w[5b7980 955738],
    toolmaker: %w[9b6047 8f9b9b], nurse: %w[7f9d99 977990],
    artist: %w[ba8b92 7eaa9b], explorer: %w[929c72 8099a6],
    teacher: %w[81a298 c7a86c], carrier: %w[b68064 87a094],
    tailor: %w[a98c98 91acac], jeweler: %w[93afab b1817c],
    writer: %w[c2a279 8f9ea9], nanny: %w[769785 6386a5],
    hunter: %w[8f683e 6e8469], herbalist: %w[9c9b57 87b1a1]
  }.freeze

  def initialize(role, variant)
    @shape, *swatches = WARDROBE.fetch(role)
    @role, @variant = role, variant
    # Keep accent hue and change fabric value, shirt weave and accessories.
    palette = swatches.each_with_index.map do |swatch, i|
      delta = [[0, 0, 0, 0, 0], [17, -26, 12, 8, 12], [-18, 19, -10, -6, -8]][variant][i]
      '%06x' % tone(swatch.to_s.hex, delta)
    end
    palette[1] = SHIRTS.fetch(role).fetch(variant-1) if variant.positive? && SHIRTS.key?(role)
    super(role, variant, palette.join('.'))
  end

  def torso
    @apron = @shape == :bib
    @sleeve = %i[waistcoat bib field mail].include?(@shape) ? @shirt : @coat
    cloth(88, 80, 32, 24, @shirt)
    cloth(120, 80, 32, 24, @pants)
    [[64, 24], [88, 32], [120, 24], [144, 32]].each do |x, w|
      cloth(x, 104, w, 48, @coat)
      cloth(x, 104, w, 26, @shirt) if @apron
    end
    case @shape
    when :bib then apron
    when :tunic, :smock then jacket
    when :field, :fleece then outdoors
    when :waistcoat then vest
    when :robe, :sash then tunic
    when :mail then tabard
    end
    belt
    details
  end

  def apron
    [4, 24].each do |x|
      panel(x, 0, 4, 17, @leather)
      panel(x, 0, 2, 13, tone(@leather, 33))
      panel(x, 8, 4, 4, GOLD)
      panel(x, 8, 2, 2, LIGHT)
    end
    12.times do |step|
      [step, 11 - step].each do |i|
        rect(146 + i*2, 104 + step*2, 4, 2, @leather)
        rect(146 + i*2, 104 + step*2, 2, 2, tone(@leather, 28))
      end
    end
    cloth(92, 115, 24, 16, @coat)
    panel(4, 11, 24, 2, @stitch)
    collar(12, @accent)
    mark(96, 117, VillageArt::ROLES.fetch(@role), 1)
    if @variant == 1
      pocket(3, 35, 12, 9)
    elsif @variant == 2
      6.times { |i| panel(5 + i*4, 41, 2, 2, @stitch) }
    end
  end

  def jacket
    collar(16, @shirt)
    trim(144, 106, 32, @accent)
    panel(15, 8, 2, 22, @trim)
    [12, 19, 26].each do |y|
      [11, 19].each { |x| stud(x, y, @shape == :tunic ? @leather : GOLD) }
    end
    if @shape == :smock
      pocket(20, 33, 10, 9)
      mark(152, 112, VillageArt::ROLES.fetch(@role), 1)
    else
      pocket(2, 13, 7, 9) unless @variant.zero?
      rect(158, 109, 4, 9, @accent)
    end
    collar(10, @accent)
  end

  def outdoors
    collar(16, @shirt)
    panel(14, 8, 4, 21, @trim)
    [11, 18, 25].each { |y| stud(15, y, GOLD) }
    if @shape == :fleece
      [0, 24].each { |x| panel(x, 0, 8, 10, IVORY) }
      collar(28, IVORY)
      collar(18, @accent)
      rect(144, 104, 32, 9, IVORY)
      [4, 11, 20].each { |x| rect(144 + x, 111, 6, 5, IVORY) }
    else
      trim(144, 104, 32, @accent)
      collar(20, @accent)
    end
    reverse = @variant == 1
    14.times do |i|
      x = reverse ? 26 - i*2 : i*2
      panel(x, i*2, 5, 3, @leather)
      panel(x, i*2, 2, 3, tone(@leather, 40))
      rect(170 - x, 104 + i*2, 5, 3, @leather)
    end
    stud(14, 14, GOLD)
    x = reverse ? 20 : 2
    pocket(x, 19, 10, 10)
    stud(x + 4, 21, @accent)
    mark(152, 113, VillageArt::ROLES.fetch(@role), 1) if %i[poultry_keeper carrier courier].include?(@role)
  end

  def vest
    collar(28, @shirt)
    collar(20, @accent)
    collar(10, IVORY)
    panel(15, 14, 2, 16, @trim)
    [16, 22, 27].each { |y| stud(15, y, GOLD) }
    pocket(20, 16, 10, 9)
    panel(20, 15, 10, 2, @accent)
    if @variant == 2
      5.times { |i| panel(6 + i*2, 20 - i, 2, 2, GOLD) }
    end
    trim(144, 105, 32, @accent)
    rect(158, 109, 4, 20, @trim)
    rect(155, 126, 10, 4, @accent)
  end

  def tunic
    [0, 26].each { |x| panel(x, 0, 6, 44, @accent) }
    [4, 26].each { |x| panel(x, 0, 2, 44, GOLD) }
    collar(24, @shirt)
    collar(16, @accent)
    trim(144, 104, 32, @accent)
    if @shape == :sash
      12.times do |i|
        panel(i*2, i*2, 8, 4, @accent)
        panel(i*2, i*2, 2, 2, GOLD)
        rect(168 - i*2, 104 + i*2, 8, 4, @accent)
      end
    else
      mark(96, 117, VillageArt::ROLES.fetch(@role), 1)
      rect(156, 108, 8, 42, @accent)
      rect(158, 111, 4, 14, GOLD)
      rect(154, 115, 12, 3, GOLD) if @role == :priest
    end
  end

  def tabard
    [0, 24].each do |x|
      panel(x, 0, 8, 28, @trim)
      panel(x, 1, 8, 4, GOLD)
      panel(x, 6, 8, 2, @accent)
    end
    [88, 144].each do |x|
      rect(x + 7, 104, 18, 45, @accent)
      rect(x + 9, 104, 14, 44, @coat)
      mark(x + 8, 114, VillageArt::ROLES.fetch(@role), 1)
    end
    collar(18, @leather)
    collar(12, @accent)
  end

  def belt
    band = %i[robe sash smock].include?(@shape) || %i[winemaker vine_grower].include?(@role) ? @accent : @leather
    trim(64, 133, 112, band)
    panel(12, 28, 8, 6, GOLD)
    panel(14, 30, 4, 2, @leather)
    rect(157, 133, 6, 4, @accent)
    trim(64, 148, 112, @variant == 2 ? @accent : @trim)
    pocket(3, 34, 11, 9) if @variant == 1 && !@apron && @shape != :robe
    if @variant == 2
      [92, 148].each { |u| 6.times { |i| rect(u + i*4, 145, 2, 2, @stitch) } }
    end
  end

  def stud(x, y, color)
    panel(x, y, 3, 3, color)
    panel(x, y, 1, 1, LIGHT)
  end

  def details
    case @role
    when :judge
      panel(11, 3, 10, 9, IVORY)
      panel(15, 4, 2, 8, @shirt)
      stud(15, 2, GOLD)
    when :bouncer
      [5, 15, 25].each { |x| stud(x, 6, GOLD) }
      trim(144, 140, 32, @leather)
    when :farmer
      # Straw hat tied to the back. The head and its silhouette are untouched.
      rect(147, 115, 26, 10, 0x9b5826)
      rect(149, 112, 22, 16, 0xb77935)
      rect(148, 116, 24, 8, 0xf0b73e)
      rect(151, 113, 18, 13, 0xf4ca60)
      rect(154, 109, 12, 10, 0xd69539)
      rect(156, 108, 8, 4, 0xffe295)
      rect(154, 116, 12, 3, @accent)
      collar(20, @accent)
    when :miller, :baker
      [[3,34],[7,38],[23,21],[25,24],[19,40],[5,41]].each { |x,y| panel(x, y, 3, 3, IVORY) }
      trim(144, 142, 32, @accent) if @role == :baker
    when :brewer
      panel(11, 28, 10, 7, 0xba6235)
      panel(13, 28, 6, 6, 0xe7a15f)
      panel(14, 30, 4, 3, 0x7d4227)
      rect(155, 115, 10, 8, 0xbf733b)
      rect(157, 117, 6, 4, @leather)
    when :winemaker, :vine_grower
      mark(151, 113, :grapes, 1)
      panel(24, 31, 4, 10, @role == :winemaker ? @coat : @accent)
      panel(23, 40, 6, 3, GOLD)
    when :poultry_keeper
      panel(3, 17, 4, 5, IVORY)
      panel(8, 15, 4, 7, IVORY)
      collar(16, @accent)
    when :nurse
      panel(21, 12, 8, 3, @accent)
      panel(23, 10, 4, 8, @accent)
    when :butcher, :blacksmith, :miner
      [2, 24].each { |x| stud(x, 34, @accent) }
    when :dancer, :bard
      [1, 5, 22, 26].each { |x| stud(x, 36, GOLD) }
    end
  end

  def limbs
    super
    [[160, 16], [0, 144]].each do |x,y|
      if @role == :lumberjack
        8.times { |i| rect(x + i*8, y, 3, 32, @leather) }
        [4, 12, 20, 28].each { |i| rect(x, y + i, 64, 3, @leather) }
      elsif @shape == :mail || @role == :beekeeper
        [4, 12, 20, 28].each { |i| rect(x, y + i, 64, 2, tone(@sleeve, -35)) }
        trim(x, y, 64, @accent)
      elsif @role == :brewer
        trim(x, y + 22, 64, IVORY)
        trim(x, y + 28, 64, @leather)
      elsif @shape == :smock
        trim(x, y + 24, 64, @accent)
      end
    end
  end
end

raise 'Profession art is incomplete' unless (VillageGarment::WARDROBE.keys + UNIFORMS.keys).sort == VillageArt::ROLES.keys.sort
VillageGarment::WARDROBE.each_key do |job|
  3.times do |variant|
    suffix = variant.zero? ? '' : "_#{variant}"
    garment = VillageGarment.new(job, variant)
    garment.write("entity/townsfolk/outfit/#{job}#{suffix}")
    garment.write('entity/townsfolk/outfit/priest_female') if job == :priest && variant.zero?
  end
end

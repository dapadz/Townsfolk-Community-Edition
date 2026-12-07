# frozen_string_literal: true

# Run with Ruby 3 from the project root. All art is generated from these original
# pixel maps, with no external image sources or graphics library dependency.
require 'zlib'
require 'json'
require_relative 'VillageSymbols'
require_relative 'HarvestArt'
require_relative 'EveningArt'
require_relative 'VillageKeepsakes'
require_relative 'VillageArt'
require_relative 'ThoughtBubbles'
require_relative 'CityLifeSymbols'

ROOT = 'src/main/resources/assets/townsfolk/textures'
PALETTE = {
  'k' => 0x482716,
  'r' => 0x73351b,
  'm' => 0xa44818,
  'd' => 0xc26619,
  'o' => 0xe99724,
  'y' => 0xffc43c,
  'g' => 0xffe979,
  'h' => 0xfff9c8,
  'K' => 0x253144,
  'D' => 0x324860,
  'T' => 0x397c87,
  't' => 0x61b7b3,
  'a' => 0x96d8cc,
  'L' => 0xceebe4,
  'u' => 0x8497ae,
  'i' => 0xbbcbd6,
  'e' => 0xe4e6d9,
  'w' => 0xfffef6,
  'B' => 0x271e34,
  'P' => 0x5a2448,
  'p' => 0x912e51,
  'R' => 0xbe3b61,
  'f' => 0xf57478,
  'F' => 0xffae97,
  'v' => 0xc699b9,
  'V' => 0x8d598f,
  'j' => 0x55395e,
  'b' => 0x472726,
  'c' => 0x634037,
  'M' => 0x8e5133,
  'n' => 0xb97541,
  's' => 0xdb9e5e,
  'S' => 0xefc788,
  'A' => 0xffe0ad,
  'X' => 0x375429,
  'x' => 0x6b9b30,
  'l' => 0xa3c741
}.freeze

SYMBOLS = {
  cow: %w[
    ................
    ..kk........kk..
    ..kikkkkkkkkik..
    ..khkwnMnwweik..
    kkkMwwMMMeweMkkk
    knnnwMMMMMeMMMnk
    .kckwMwwMMeeMck.
    ...kkwiiwwikk...
    ...kBweiewiBk...
    ...kwweiewwik...
    ...kPppppppPk...
    ...kfPPffPPpk...
    ...krpppppprk...
    ....kMMMMMMk....
    .....kkkkkk.....
    ................
  ],
  sheep: %w[
    ................
    .....kkkkkk.....
    ...kkwwwweikk...
    ..kwwwweewweik..
    ..kwewweeewwik..
    kkwwieeeewieeikk
    knkweMnssnMeiknk
    .kknnssAssnnMkk.
    ..kBeknsnnkeBk..
    ..kMnnMnnMnnMk..
    ..kiennnnnnnck..
    ...kwesffpseiK..
    ...kwwnMMneik...
    ....kieweeik....
    .....kkkkkk.....
    ................
  ],
  pig: %w[
    ................
    .kkkk......kkkk.
    .kfffkkkkkkffpk.
    .kfRFFFFFfffRpk.
    .kkpFFFFffffpkk.
    ..kffFffffffpk..
    ..kwBffffffBwk..
    ..keBffffffBik..
    ..kfffppppffpk..
    ..kffpFFFFpppk..
    ..kfpfPPffPPpk..
    ..kppfPPffPPpk..
    ..kRpffffffppk..
    ...kRppppppRk...
    ....kkkkkkkk....
    ................
  ],
  rabbit: %w[
    ...kk......kk...
    ..ksnk....ksnk..
    ..kAfk....kfsk..
    ..kAfk....kfsk..
    ..kAfk....kfsk..
    ..kspkkkkkkpnk..
    ...kssAAAAssK...
    ..ksAAAAAsssnK..
    ..kAhAsAAAssnk..
    ..kBewAssAeiBk..
    .ksssnAhhAnsnMk.
    .khAswhhhwsshnk.
    ..kAwwppppwwsk..
    ...kswwwwewnk...
    ....kkkkkkkk....
    ................
  ],
  goat: %w[
    ..kk........kk..
    ..kMk......kMk..
    ..knk..kk..knk..
    ..kMkkkwwkkkMk..
    kkkMkeewweikMkkk
    keseieeewweeisek
    .kkiwwweewwiikk.
    ...kBnwwewnBk...
    ...keewwweiek...
    ...kiveeeevek...
    ....kMneinMk....
    ....ksMMMnsk....
    .....kiwwik.....
    ......kiek......
    .......kk.......
    ................
  ],
  horse: %w[
    ...kk.....kk....
    ...kMk...kMMk...
    ...kskkkkkMnk...
    ...knnMMcckMk...
    ..knsAMMccckk...
    ..ksAhhnMMcck...
    ..ksswhnnncck...
    ..kBswennnccck..
    ..knnwwnMMckck..
    .kMnnweMMMgkck..
    .kossyggMMckkk..
    .kMMnnnMMcck....
    .kcknnnckck.....
    ..kcnnncck......
    ...kkkkkk.......
    ................
  ],
  cheese: %w[
    ................
    ................
    .........kkk....
    .......kkggyk...
    .....kkghhhgyk..
    ...kkghhgddgyyk.
    .kkghghggoyyyyk.
    .kgggddyyyyyyok.
    .kyyyyymoooordk.
    .kygoyyoooormdk.
    .kyrryggooyoddk.
    .kydoyyormoodk..
    .kyyoyyodddkk...
    .koodddddkk.....
    ..kkkkkkk.......
    ................
  ],
  wiki: %w[
    ................
    .......kkkkk....
    .....kkggkkTk...
    ...kkggkTatTK...
    .kkggkkTttTKK...
    kggkkTttohTTK...
    kTkTttohhgTKK...
    kTkTthghottTK...
    kTkTttotTTTKK...
    kTktttTTTkkiK...
    kTktTTTkkweiK...
    kTkTTkkewiKKK...
    kTkkkewiKKpRk...
    kkweiKKK..kpk...
    .kkkk.....k.k...
    ................
  ]
}.merge(VillageSymbols::MAPS).freeze

class Pixels
  def initialize(size)
    @size = size
    @art = Array.new(size) { Array.new(size, 0) }
  end

  def rect(x, y, w, h, color)
    raise 'Out of bounds' unless x >= 0 && y >= 0 && x+w <= @size && y+h <= @size

    (y...y+h).each { |j| @art[j].fill(color << 8 | 255, x, w) }
  end

  def mark(x, y, icon, scale, shadow = nil)
    SYMBOLS.fetch(icon).each_with_index do |row, j|
      raise "Bad row #{icon}" unless row.size == 16
      row.each_char.with_index do |pixel, i|
        next if pixel == '.'
        rect(x + i*scale, y + j*scale, scale, scale, shadow || PALETTE.fetch(pixel))
      end
    end
  end

  def chunk(key, data)
    [data.bytesize].pack('N') + key + data + [Zlib.crc32(key + data)].pack('N')
  end

  def write(path)
    body = @art.map { |row| "\0" + row.pack('N*') }.join
    header = [@size, @size, 8, 6, 0, 0, 0].pack('NNCCCCC')
    png = "\x89PNG\r\n\x1a\n".b + chunk('IHDR', header) + chunk('IDAT', Zlib::Deflate.deflate(body, 9)) + chunk('IEND', '')
    File.binwrite("#{ROOT}/#{path}.png", png)
  end

  def emblem(icon)
    rect(2, 2, 60, 60, 0x382419)
    rect(4, 4, 56, 56, 0xa67241)
    rect(7, 7, 50, 50, 0x54351d)
    rect(5, 5, 54, 2, 0xe9b86c)
    rect(6, 57, 52, 2, 0x764527)
    4.times do |j|
      rect(9, 8 + j*12, 46, 11, [0x96623b,0x905834][j%2])
      rect(10 + j%2*26, 10 + j*12, 18, 2, 0xa97145)
    end
    mark(9, 10, icon, 3, 0x613b22)
    [6, 53].product([6, 53]).each do |x,y|
      rect(x-1,y-1,7,7,0x674225)
      rect(x,y,5,5,0xd39844)
      rect(x,y,3,3,0xffea99)
    end
    mark(8, 7, icon, 3)
  end

  def contract(icon)
    rect(9,4,43,55,0x573929)
    rect(12,6,38,51,0xc4975b)
    rect(12,6,36,49,0xedd5a1)
    rect(12,6,36,2,0xffe6b5)
    rect(15,10,30,2,0xc3a068)
    mark(16, 13, icon, 2)
    rect(15,47,19,2,0xc3a068)
    rect(15,51,11,2,0xc3a068)
    rect(39,51,6,10,0x6a2a27)
    rect(47,51,5,11,0x842b27)
    rect(37,44,16,10,0x842b27)
    rect(40,41,10,16,0x842b27)
    rect(39,45,12,8,0xc44334)
    rect(41,43,8,12,0xc44334)
    rect(41,45,4,3,0xff8a66)
    rect(45,48,3,4,0xa7342b)
  end
end

unless ARGV.include?('--city-life-only')
  ThoughtBubbles.draw
  exit if ARGV.include?('--thoughts-only')
  VillageArt.signs
end

# Each palette gives the outer garment, shirt, neckerchief, trousers and leather.
UNIFORMS = {
  cattle_keeper: %w[995331.8fa9ac.b83327.405069.553527 624431.ceb782.506f82.534738.44291c c98e50.5f8888.942c23.344758.4d2b21],
  swineherd: %w[436272.d68872.d9b176.424757.563828 53654c.c5ae75.9d4c37.464832.462e23 69484b.9faab5.d48156.4a3536.472c24],
  rabbit_keeper: %w[49704c.dabd87.bd6837.68523a.493022 65834a.efe0b3.9d4e2e.485038.513224 296c63.b9aa84.e4a345.35504d.663e27],
  goatherd: %w[8e333e.e5d6b3.386055.474438.603921 3b625e.eae2c8.b54431.453c43.563325 845739.d0b587.566445.423c30.4c3021],
  groom: %w[303f63.aeac8a.96443c.575467.382627 3b594e.e5d8aa.b16d2c.4a4537.472b1c 653044.cfb998.3b5f67.42354b.3f2828],
  cheesemaker: %w[eee5cf.578493.d9a338.4a576b.573525 f4e7ca.967240.477c83.645438.583e2c e5d4b8.568074.c16f36.425d4e.513028]
}.freeze

class Garment < Pixels
  GOLD = 0xe7ad46
  LIGHT = 0xffe890
  IVORY = 0xf3e7d2

  def initialize(role, variant, palette)
    super(256)
    @role, @variant = role, variant
    @coat, @shirt, @accent, @pants, @leather = palette.split('.').map { |color| color.hex }
    @apron = [:swineherd, :cheesemaker].include?(role)
    @sleeve = [:groom, :rabbit_keeper].include?(role) ? @coat : @shirt
    @trim = tone(@coat, -36)
    @stitch = tone(@coat, 36)
    @random = Random.new(@coat + variant)
    torso
    limbs
  end

  def tone(color, delta)
    [16,8,0].sum { |s| (((color >> s & 255) + delta).clamp(0,255)) << s }
  end

  def cloth(x, y, w, h, color)
    # Highlight vertical folds and darken the outer seams of the cloth.
    (0...h).step(2) do |j|
      (0...w).step(2) do |i|
        edge = [i, w-i-2].min
        light = edge < 2 ? -24 : edge < 4 ? -10 : 4
        light += [7,11,2,-6,-2,4,0,-12][(i/2+j/18)%8] + @random.rand(-5..5)
        light += j < 4 ? 8 : j > h-6 ? -9 : 0
        rect(x+i, y+j, 2, 2, tone(color,light))
      end
    end
  end

  def trim(x,y,w,color)
    rect(x,y,w,4,tone(color,-20))
    rect(x,y,w,2,tone(color,20))
  end

  def torso
    # TownsfolkModel uses a 64x64 skin at 4x resolution. These faces start
    # at (16,20). No head, nose or hand pixels belong to the clothing layer.
    cloth(88,80,32,24,@shirt)
    cloth(120,80,32,24,@pants)
    [[64,24],[88,32],[120,24],[144,32]].each do |x,w|
      cloth(x,104,w,48,@coat)
      cloth(x,104,w,24,@shirt) if @apron
      trim(x,132,w,@apron ? @accent : @leather)
      trim(x,148,w,@variant == 2 ? @accent : @trim)
    end
    if @apron
      12.times do |step|
        rect(146+step*2,104+step*2,4,2,@trim)
        rect(170-step*2,104+step*2,4,2,@trim)
      end
      rect(155,132,10,5,@accent)
    else
      trim(144,106,32,@accent)
      rect(159,112,2,20,@trim)
    end

    # Front face (22,26) through (29,37).
    if @apron
      [5,23].each do |x|
        panel(x,0,4,16,@trim)
        panel(x,0,2,14,@coat)
        panel(x,8,4,4,GOLD)
        panel(x,8,2,2,LIGHT)
      end
      cloth(92,116,24,16,@coat)
      panel(4,12,24,2,@stitch)
      if @role == :swineherd
        pocket(9,17,14,9)
        panel(12,18,3,3,GOLD)
        [[1,35],[27,38],[19,40],[5,41]].each { |x,y| panel(x,y,3,3,tone(@coat,-18)) }
      else
        panel(8,16,16,10,@trim)
        panel(9,16,14,9,@coat)
        mark(96,118,:cheese,1)
        panel(14,28,5,4,@accent)
        3.times { |i| panel(15-i*2,32+i*3,3,3,@accent) }
      end
      collar(10, @accent)
      return
    end

    if @role == :cattle_keeper
      cloth(98,104,12,26,@shirt)
      [8,22].each { |x| panel(x,0,2,28,@trim) }
      3.times { |i| panel(18,15+i*4,2,2,GOLD) }
      collar(22,@accent)
      panel(15,9,4,7,tone(@accent,-12))
      pocket(1,16,7,9)
    elsif @role == :rabbit_keeper
      panel(15,0,2,30,@trim)
      collar(16,@shirt)
      14.times { |i| panel(27-i*2,i*2,4,3,@leather) }
      pocket(1,26,12,13)
      panel(6,23,3,5,0xe68c37)
      panel(4,20,3,3,0x88af50)
      panel(8,19,3,4,0x9ab756)
    elsif @role == :goatherd
      collar(16,@accent)
      5.times do |i|
        panel(1+i*3,i*2,5,5,IVORY)
        panel(26-i*3,i*2,5,5,IVORY)
      end
      panel(14,12,4,2,@leather)
      panel(13,14,6,5,GOLD)
      panel(11,18,10,2,GOLD)
      panel(14,15,2,3,LIGHT)
      [22,26].each { |y| panel(12,y,8,2,@accent) }
    else
      collar(18,@shirt)
      panel(14,4,4,8,@accent)
      [7,21].each do |x|
        [13,19,25].each do |y|
          panel(x,y,3,3,GOLD)
          panel(x,y,2,1,LIGHT)
        end
      end
      13.times { |i| panel(i*2,2+i*2,4,3,@leather) }
      [0,24].each { |x| panel(x,0,8,3,GOLD) }
    end
    panel(12,27,8,6,GOLD)
    panel(14,29,4,2,@leather)
    if @variant == 1
      pocket(21,29,10,10)
    elsif @variant == 2
      5.times { |i| panel(3+i*6,42,2,2,@stitch) }
    end
  end

  def panel(x,y,w,h,color)
    rect(88+x,104+y,w,h,color)
  end

  def collar(width,color)
    (width/4).times do |i|
      panel(16-width/2+i*2,i*2,width-i*4,3,tone(color, -i*5))
    end
  end

  def pocket(x,y,w,h)
    panel(x,y,w,h,@trim)
    panel(x+1,y+1,w-2,h-2,@coat)
    panel(x,y,w,2,@stitch)
    panel(x+w/2-1,y+2,2,2,GOLD)
  end

  def limbs
    [[160,16],[0,144]].each do |u,v|
      cloth(u+16,v-16,32,16,@sleeve)
      4.times do |i|
        x = u + i*16
        cloth(x,v,16,36,@sleeve)
        if @role == :cattle_keeper || @role == :cheesemaker
          [5,15,25].each { |j| rect(x,v+j,16,2,tone(@sleeve,-17)) }
          [3,11].each { |j| rect(x+j,v,2,30,tone(@sleeve,17)) }
        end
        trim(x,v,16,GOLD) if @role == :groom
        trim(x,v+32,16,@role == :goatherd ? IVORY : @accent)
        rect(x,v+28,16,2,tone(@sleeve,-16)) unless @variant.zero?
      end
    end
    [64,128].each do |u|
      cloth(u+16,152,16,16,@pants)
      cloth(u+32,152,16,16,tone(@leather,-20))
      boot = @role == :groom ? 192 : 200
      4.times do |i|
        x = u + 16*i
        cloth(x,168,16,boot-168,@pants)
        cloth(x,boot,16,216-boot,@leather)
        trim(x,boot,16,tone(@leather,12))
        rect(x,214,16,2,tone(@leather,-27))
        rect(x+3,boot+4,3,3,GOLD) if i.zero? && !@apron
      end
    end
  end
end

require_relative 'CityLifeArt'
exit if ARGV.include?('--city-life-only')

UNIFORMS.each do |job, palettes|
  palettes.each_with_index do |palette, i|
    suffix = i.zero? ? '' : "_#{i}"
    Garment.new(job, i, palette).write("entity/townsfolk/outfit/#{job}#{suffix}")
  end
end

require_relative 'VillageClothes'

VillageSymbols::ITEMS.each do |name, motif|
  sprite = Pixels.new(16)
  sprite.mark(0, 0, motif, 1)
  VillageArt.item(name, sprite)
end

%i[grape hop flower].each do |crop|
  4.times do |stage|
    id = :"#{crop}_crop_#{stage}"
    sprite = Pixels.new(16)
    sprite.mark(0, 0, id, 1)
    sprite.write("block/#{id}")
  end
end

VillageSymbols::KEEPSAKES.each do |name, motif|
  factor = name == :village_ledger ? 4 : 1
  sprite = Pixels.new(16 * factor)
  sprite.mark(0, 0, motif, factor)
  VillageArt.item(name, sprite)
end

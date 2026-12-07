# frozen_string_literal: true

# Run with ruby tools/DrawHusbandryArt.rb --city-life-only
# All surfaces use TownsfolkModel's 64 x 64 UV layout at 4x resolution.
class CityGarment < Garment
  def torso
    @sleeve = @coat if @role != :elder || @variant.odd?
    cloth(88, 80, 32, 24, @shirt)
    cloth(120, 80, 32, 24, @pants)
    [[64, 24], [88, 32], [120, 24], [144, 32]].each { |x,w| cloth(x, 104, w, 48, @coat) }
    case @role
    when :bath, :bath_female then wrap
    when :physician then doctor
    else elder
    end
  end

  def wrap
    # Linen robes with a contrasting woven border, towel turban or felt sauna cap.
    female = @role == :bath_female
    cloth(32, 0, 32, 32, @coat)
    cloth(0, 32, 128, 12, @coat)
    trim(0, 42, 128, @accent)
    cloth(0, 46, 32, 6, @coat) if female
    cloth(64, 46, 64, 6, @coat) if female
    8.times do |i|
      rect(34 + i*3, 32 + i, 8, 3, @stitch) if female
      rect(90 + i*2, 104 + i*2, 7, 3, @trim)
      rect(112 - i*2, 104 + i*2, 6, 4, @accent)
      rect(112 - i*2, 104 + i*2, 2, 3, @shirt)
    end
    rect(98,120,5,32,@accent)
    trim(64, 127, 112, @accent)
    trim(64, 131, 112, @accent)
    cloth(108, 128, 6, 6, @shirt)
    cloth(106, 134, 4, 12, @accent)
    cloth(112, 134, 4, 8, @accent)
    trim(64, 148, 112, @accent)
    14.times { |i| rect(66+i*8,144,3,3,@accent) } if female
  end

  def doctor
    cloth(98,104,12,30,@shirt)
    7.times do |i|
      rect(92+i,104+i*2,5,3,@accent)
      rect(111-i,104+i*2,5,3,@accent)
      rect(103,120+i*4,2,2,GOLD)
    end
    rect(108,116,10,10,@accent)
    rect(112,117,2,8,IVORY)
    rect(109,120,8,2,IVORY)
    trim(64, 134, 112, @leather)
    rect(101,134,6,4,GOLD)
    cloth(88,135,10,10,@leather)
    trim(88,135,10,GOLD)
    trim(64,148,112,@accent)
  end

  def elder
    female = @role == :elder_female
    grey = [0xAAA9A0,0xC6C1AE,0x8B8C88,0xD4CABC][@variant]
    cloth(32,0,32,32,grey)
    cloth(0,32,128,12,grey)
    cloth(0,44,32,26,grey)
    cloth(64,44,64,26,grey)
    [32,60].each { |x| cloth(x,44,4,10,grey) }
    [36,52].each { |x| rect(x,48,8,2,grey) }
    if @variant.even?
      # Thin spectacles sit on the nose, leaving both eyes open.
      [34,50].each do |x|
        [50,61].each { |y| rect(x,y,12,2,@leather) }
        [x,x+10].each { |u| rect(u,52,2,9,@leather) }
        rect(x+2,52,2,2,IVORY)
      end
      rect(46,54,4,2,@leather)
    else
      cloth(32,0,32,32,@accent)
      cloth(0,32,128,10,@accent)
      trim(0,40,128,@trim)
      cloth(0,44,32,26,@accent) if female
      cloth(64,44,64,26,@accent) if female
    end
    if female
      cloth(64,104,112,12,@accent)
      7.times do |i|
        rect(88+i*2,116+i,32-i*4,3,@accent)
        rect(88+i*2,118+i,3,2,IVORY)
        rect(117-i*2,118+i,3,2,IVORY)
      end
      rect(101,119,6,6,GOLD)
      rect(102,120,3,3,LIGHT)
      trim(64,144,112,@accent)
    else
      cloth(98,104,12,12,@shirt)
      5.times do |i|
        rect(94+i*2,104+i*3,4,4,@accent)
        rect(110-i*2,104+i*3,4,4,@accent)
      end
      rect(102,118,4,34,@trim)
      4.times { |i| rect(102,120+i*8,3,3,GOLD) }
      cloth(109,130,10,10,@trim)
      trim(109,130,10,@accent)
      cloth(40,64,16,4,grey) if @variant < 2
    end
    trim(64,148,112,@trim)
  end

  def limbs
    super
    robe = [:bath,:bath_female].include?(@role)
    length = robe ? (@role == :bath_female ? 26 : 14) : @role == :elder_female ? 30 : @role == :physician ? 12 : 0
    return if length.zero?
    [64,128].each do |x|
      cloth(x+16,152,16,16,@coat)
      cloth(x,168,64,length,@coat)
      trim(x,164+length,64,@accent)
      if robe
        cloth(x,168+length,64,40-length,@pants)
        cloth(x,208,64,8,@leather)
        trim(x,208,64,@accent)
      end
    end
  end
end

{
  physician: %w[ece4ce.427571.22686b.3c5664.633c2c dedbcf.5a7982.385d7a.405157.714632 f6ecd4.7f4e42.92362c.484853.664534],
  pensioner: %w[49596d.e2d4b8.aa5840.4f4641.553727 626449.e7d6b1.81462d.49444a.453026 834837.e1dacb.39575c.374553.463020 60445e.e5c7ac.c6904e.444551.483728],
  pensioner_female: %w[586470.e8c799.913e45.454555.4e352c 734454.dcb996.c57850.784c65.623c2d 456458.eddfc9.9973a2.3b5143.59332d 405579.fddbb8.649dac.40495c.3e3027],
  bath: %w[d9eee9.fff8d9.267288.8bbfc3.815634],
  bath_female: %w[f5e1cd.fff6df.b54f62.d3a8a0.844637]
}.each do |name, palettes|
  palettes.each_with_index do |palette, i|
    role = name.to_s.sub('pensioner','elder').to_sym
    CityGarment.new(role, i, palette).write("entity/townsfolk/outfit/#{name}#{i.zero? ? '' : "_#{i}"}")
  end
end

band = Pixels.new(256)
[20,26,32].each do |y|
  band.rect(160,y,64,6,0xcac1ac)
  band.rect(160,y,64,4,0xfffaeb)
end
band.write('entity/townsfolk/outfit/dressing')
contract = Pixels.new(64)
contract.contract(:physician)
VillageArt.item(:contract_physician,contract)
%i[herbal_tea bandage healing_salve fever_tonic splint recovery_broth potent_remedy].each do |item|
  sprite = Pixels.new(16)
  sprite.mark(0,0,item,1)
  VillageArt.item(item,sprite)
end

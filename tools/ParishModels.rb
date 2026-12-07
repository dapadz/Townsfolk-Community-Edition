# frozen_string_literal: true

# Original multipart grave markers and low beds. No world blocks outside the two-cell plot are changed.
require 'json'
ROOT = 'src/main/resources/assets/townsfolk'
def save(path, object)
  File.write("#{ROOT}/#{path}.json", JSON.pretty_generate(object, indent: '  ', array_nl: '') + "\n")
end

def box(x,y,z,xx,yy,zz,material)
  sides = %w[north south west east up down].to_h { |side| [side, {texture: "##{material}"}] }
  {from: [x,y,z],to: [xx,yy,zz],faces: sides}
end

def model(id, materials, parts)
  textures = materials.transform_values { |name| "minecraft:block/#{name}" }
  save("models/block/#{id}",{parent: 'minecraft:block/block',textures: textures.merge(particle: '#base'),elements: parts})
end

def variants(id,key,count)
  states = {}
  count.times do |i|
    %w[north east south west].each_with_index do |side,r|
      states["facing=#{side},#{key}=#{i}"]={ model: "townsfolk:block/#{id}_#{i}", y: r*90 }
    end
  end
  save("blockstates/#{id}",{variants: states})
end

# Slate, oak, cross, marble, double family marker and bronze-tipped civic memorial.
[
  %w[stone_bricks andesite polished_andesite],
  %w[spruce_planks stripped_oak_log oak_planks],
  %w[cobblestone smooth_stone polished_andesite],
  %w[quartz_bricks quartz_block_side sandstone_top],
  %w[tuff_bricks polished_tuff polished_andesite],
  %w[polished_blackstone polished_deepslate gold_block]
].each_with_index do |(base,body,trim),i|
  parts = [box(1,0,3,15,1,13,:base),box(2,1,4,14,2,12,:trim)]
  case i
  when 2
    parts << box(6,2,7,10,16,10,:body) << box(2,10,7,14,13,10,:body)
    parts << box(2,2,6,14,9,10,:body)
  when 4
    parts << box(1,2,6,15,11,10,:body)
    [1,8].each { |x| parts << box(x,11,6,x+7,12,10,:trim) << box(x+1,12,6,x+6,13,10,:trim) }
  else
    parts << box(2,2,6,14,11,10,:body)
    parts << box(1.5,11,5.5,14.5,12,10.5,:trim)
    if i == 1
      parts << box(3,12,6,13,13,10,:body) << box(5,13,6,11,14,10,:body)
    elsif i == 5
      parts << box(4,12,6,12,14,10,:body) << box(6,14,6,10,15,10,:trim)
    else
      parts << box(3,12,6,13,13,10,:body) << box(4,13,6,12,14,10,:body) << box(6,14,6,10,15,10,:body)
    end
  end
  parts << box(2.5,2.7,5.75,13.5,9,6.1,:plaque)
  [3,12.3].each { |x| parts << box(x,3,5.55,x+0.7,3.7,5.8,:trim) << box(x,8,5.55,x+0.7,8.7,5.8,:trim) }
  model("gravestone_#{i}",{base:base,body:body,trim:trim,plaque:'gray_terracotta'},parts)
end
variants('gravestone','style',6)

4.times do |care|
  mats = {base:care==3 ? 'mossy_stone_bricks' : 'stone_bricks', soil:care==3 ? 'moss_block' : 'coarse_dirt',
    red:'red_wool', white:'white_wool', green:'green_wool', wax:'sandstone_top', fire:'yellow_concrete'}
  parts=[box(2,0,1,14,2,16,:soil),box(1,0,0,2,3,16,:base),box(14,0,0,15,3,16,:base),
    box(2,0,0,14,3,1,:base),box(2,0,15,14,3,16,:base)]
  if [1,2].include?(care)
    [[4,4,5,:white],[10,7,7,:red],[6,10,5,:red],[4,13,6,:white]].each do |x,z,h,flower|
      parts << box(x,2,z,x+1,h,z+1,:green) << box(x-1,3,z,x+2,4,z+1,:green)
      parts << box(x-0.8,h,z-0.8,x+1.8,h+1,z+1.8,flower) << box(x,h+1,z,x+1,h+1.5,z+1,:fire)
    end
  end
  if care==2
    parts << box(9,2,11,13,3,15,:base) << box(10,3,12,12,7,14,:wax)
    parts << box(10.5,7,12.5,11.5,9,13.5,:fire)
  end
  model("grave_bed_#{care}",mats,parts)
end
variants('grave_bed','care',4)

# frozen_string_literal: true

module VillageSymbols
  # The seed packets show each plant's colours on the front and a different
  # sprig at the opening. The opened sack of flour has a wider, rounded base.
  icon :hop_seeds, %(
    ........XXX
    ....XXX.XlX
    ..XXlxXXxX
    ...XxxXxXX
    ...kkkkkkkk
    .kkhghSAAynk
    .kSnkkknnnMk
    .kAAAXxXASnk
    .kAAXllxXSnk
    .kSSXlxlXSnk
    .kSSSXlxXsnk
    .ksSSSXXSsnk
    .kknnnnnnMMk
    ..kkkkkkkkk
  )
  icon :grape_seeds, %(
    ......XXX
    ...XXXllxXX
    ...XllXXxxxX
    ....XxXnkXX
    ..kkkkkkkkk
    .kASAAASSSSk
    .kknnnnnnkkk
    .kAAXllXASnk
    .kSAvVvVvVnk
    .kSSjVjjVSnk
    .kSSSvVvVsnk
    .kssssjjssnk
    ..knnnnnMMk
    ...kkkkkkk
  )
  icon :flower_seeds, %(
    .....fFf
    ....FfgFfk
    .....RRpk
    ..XX..x...X
    ...XlxXxlxX
    ..kkkkkkkkk
    .khSSSAAAAsk
    .kknnnnnnkkk
    .kAAAFFfASnk
    .kAAffgyfSnk
    .kSSfRRfSSnk
    .kSSSxlXSsnk
    .kknnnnnnMMk
    ..kkkkkkkkk
  )
  icon :flour, %(
    .....KKKK
    ...KKwwweKK
    ..KwewwwweeK
    .kSkkSSSSkkSk
    ..kSSAAASAsk
    ..kknnnnnkkk
    ..kweeweiwik
    .kweewyggweik
    .kweSyoyoweik
    kweweiogyoweuK
    kweweeyoeweiuK
    kieweeyeweiiuK
    kieweeeeiiiuuK
    .KiiiiiiuuuuK
    ..KKKKKKKKKK
  )
  icon :mulled_wine, %(
    ....e..i...k
    ...i..i...knk
    ....i....knk
    ..kkkkkkknk
    .kghgffRppPk
    kffoyRppppPPK
    kkkkkkkkkkkkkkk
    kRffRRRppppkKik
    kfRRRgRRRppK.iK
    kRffgggRRppKKuK
    kRRRRgRRpppkkK
    kpRRRRRpppPk
    kPPppppppPPk
    .kkkkkkkkkk
  )
  icon :punch, %(
    .......XllX..kk
    .....XXxlX..knk
    ...XXxlXX..knk
    .kkffgkykkknk
    KwwffffgffnRtK
    KLfffffRRRppaK
    KaRffRRRpppptK
    .KaRRRppppptK
    ..KtppppppTK
    ...KKTTTTKK
    .....KeaK
    .....KeaK
    .....KiaK
    ...KKeeeaKK
    ...KKKKKKKK
  )
  icon :egg, %(
    .....KKK
    ...KKwweK
    ..KwwwwwKKK
    ..KweewwwweK
    .KwwyyyoowweK
    KwwwyggyoowweK
    KweeygyyodweeK
    KiweoyyoddeeiK
    .KiewoddweeiiK
    .KieewwwwiiuK
    ..KKiieiiKKK
    ....KKKKK
  )
  icon :bun, %(
    ....kkkkkk
    ..kkyghhhgkk
    .khgyyohhyook
    kgyyyohhyyoodk
    khhyyhhyyhhhhk
    kyhhhhhhyooddk
    kygyhhyooddddk
    koyhhyooooodmk
    kdhhyoodddmmmk
    .kooddddmmmrk
    ..kkkkkkkkkk
  )
  icon :cake, %(
    .....kkkkkk
    ...kkhggyook
    ..kgghhggyyykk
    .kghhgggyyyoddK
    .kgysgyooooddmK
    .kywhoyAAySAnmK
    .khASnnnoonMnnK
    .kygyyyyyyooddK
    .khAAAASASAsnnK
    .koyyooooooddmK
    .kooddddddmmmk
    ..kkkkkkkkkkk
  )
  icon :pie, %(
    .....k...k
    ....k...k
    .....k...k
    ...kkkkkkkk
    .kkhgyyoygykk
    khggpoygyhoyok
    kgyyyooppoyyok
    kyoopgygyyoook
    KikkkmmmmmkkuiK
    .KiiiieiiiiuuK
    ..KuuuuuuuuDK
    ...KKKKKKKKK
  )
  icon :cake_soul, %(
    ...kkkkkkk
    .kkAAAAAsskk
    kAegggSooSSAk
    kheyyogfoySok
    khyyooogyySok
    kyoofpgggyyok
    kgoooggoyoyok
    keyyyggoyyyok
    .kggSoooyook
    ..kdooodddk
    ...kkkkkkk
  )
  icon :candy, %(
    ....kkkkk
    ..kkgyyookk
    .khygyyooodk
    khgyhyooRoook
    kgyfyRRRfRRRk
    kfFfRRRfRRppk
    kfRRRRRppppPk
    .kRRRpppppPk
    ..kpppPppPk
    ...kkkkkkk
    .....kSk
    .....kSk
    .....knk
    .....knk
    .....kkk
  )
  icon :goose, %(
    ............kk
    ..........kkAak
    ....kkkk.kSAkk
    ..kkyggoknkk
    .khygyooddk
    khyyyyoooodk
    kgyoooyyyookkk
    koodooyggyodAAk
    kddmddyyoyodkk
    .kmmmmddmmmk
    ..kkkkkkkkk
  )

  # The cross models stand on row 15. Align stems to the same two middle
  # pixels across all four stages, without squeezing every stage to full height.
  def self.plant(key, *stages)
    raise "Missing stages for #{key}" unless stages.size == 4
    stages.each_with_index do |art, i|
      rows = art.split
      name = :"#{key}_crop_#{i}"
      icon(name, *(Array.new(16 - rows.size, '.') + rows))
      raise "Floating #{name}" unless MAPS.fetch(name).last[7, 2].delete('.').size > 0
    end
  end

  plant :grape, %(
    .......xlx
    ..xlx..xX
    ...XlxXX
    .....XX
  ), %(
    ........xlxX
    .......xlxxx
    ..xx....XX
    .xllx..xX
    .XxlxxxX..xx
    ...XXXxxXxlxX
    ......XkxXX
    ......nk
  ), %(
    ...xlx.....xx
    ..xlxlxX..xlxx
    ...xxxXx..XxxX
    ....XXxxXX.X
    ..ggxXX.xXxxX
    ..yg...XX...hyg
    ..x...knX...yg
    .xlx.xxnX.xlx
    ..XXx.nnX.Xxx
    .....XnknxX
    ......nk
    ......Mk
  ), %(
    ...xlX......xx
    .XXllxX...XxllxX
    xlllxxXxxXxlxlxX
    .XxxX...lxxxXX
    ..XXxx.XxXXxX
    .vBVvBxXXX.vBvVB
    .VjVjj.XnX.VjVjB
    ..vVVjXnk..vVVj
    ..jVjB.nk...VjB
    ...jB..nk...jB
    ...xx..nX..xlxX
    ..xllxnnkXxxlxx
    ...XxxXXnx.XX
    .......nk
    .......nM
    .......Mk
  )
  plant :hop, %(
    .....xx
    .xlx.xlX
    ..XXXxX
    ....XX
  ), %(
    ....xlx
    ....xX
    ..xx.X..XX
    .xllxX.xllX
    ..XxxXXxxX
    .....xX
    ....xX
    ....XX
  ), %(
    .......xlx
    .....xxXX
    ....xllxx
    ....XxxXxxxX
    .......X..gy
    ..xlx.xx...y
    ..XllxX
    ...XxxXX.Xllx
    .......xXxxX
    .......XX
    ......xxX
    ......XX
  ), %(
    .......xlxX
    .....xlxxxXX
    ....xlxxXX..X
    ...XxXxXx..lgx
    ....X..XX..glxX
    ..glxX..xX.xlx
    .xlgxlXxX...x
    .XxlxlXxX.lxxX
    ..XllxXxxxX
    ...xx.xx..XX
    ......xX..glxX
    ..xllxXX.xllxX
    ..XxxxXX..xlxX
    ......xX..XxX
    .......xX
    .......XX
  )
  plant :flower, %(
    ....lx
    ..xxXXxx
    ....XX
  ), %(
    ........Xx
    ....xx..x
    ...xlx..X
    ....X.xX.xlx
    ...xxXXxxXX
    .....XX
  ), %(
    .......ff
    .......Rx
    ..vv...X
    ..Vx...X...yg
    ...X.xlx...ox
    ...xx.X.X..X
    ....x.xxX.Xx
    .xlx.XXxXxx
    ..XxxXXX.xlxX
    ....xxxXxxXX
    .....XXX
  ), %(
    .......fF
    ......ffgFf
    .......Rfp
    ..vv...X
    .vghv..x....hg
    ..Vj...X...gyyg
    ...x.xxX....oo
    ...xx.X.....X
    ....x.xX..x.x
    ....x.XX.xlxX
    .xlx.xxXX.Xx
    ..XxxXXxXXxX
    ...XXxXXxXXX
    ......XX
  )

  ITEMS = {
    hops: :hop, grapes: :grapes, mug_of_beer: :mug, wine: :bottle, mulled_wine: :mulled_wine,
    grape_seeds: :grape_seeds, hop_seeds: :hop_seeds, flower_seeds: :flower_seeds, flour: :flour,
    midsummer_punch: :punch, harvest_loaf: :loaf, honey_cake: :cake, mince_pie: :pie,
    soul_cake: :cake_soul, fried_egg: :egg, hot_cross_bun: :bun, toffee_apple: :candy, roast_goose: :goose
  }.freeze
end

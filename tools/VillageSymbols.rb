# frozen_string_literal: true

# Each motif is a hand-set pixel map. Rows are left aligned within the motif,
# then the silhouette is centred once, before the sign/contract integer scales.
module VillageSymbols
  MAPS = {}

  def self.icon(name, *rows)
    rows = rows.first.split if rows.size == 1
    width = rows.map(&:size).max
    raise "Invalid glyph #{name} (#{width}x#{rows.size})" unless (1..16).cover?(width) && (1..16).cover?(rows.size)
    raise "Duplicate glyph #{name}" if MAPS.key?(name)

    left = '.' * ((16 - width) / 2)
    result = Array.new(16, '.' * 16)
    rows.each_with_index { |line, y| result[(16 - rows.size) / 2 + y] = (left + line).ljust(16, '.') }
    MAPS[name] = result.freeze
  end

  # Fields, hillsides and cellars
  icon :grain, %(
    ...........kk
    ..........kggk
    ......kk.khgyk
    .....khgkkgyok
    .....kgyokyok
    ..kk..kyokkkkkk
    .khgk.kokhgyyok
    .kgyokkkgyyook
    ..kyodkookkkk
    kk.kokkkkkk
    kygkkkggyok
    .kyokgyook
    .kookkkk
    .kok
    kok
    kk
  )
  icon :hop, %(
    ..........kk
    .....XX..kyk
    ...XXxlXXnk
    ..XlllxXnxXX
    .XlxXxXllllX
    XxlglXlxXxxX
    XllxXglXllxxX
    XxXXllxXglxxX
    XlgXlxXXXxxX
    .XxxXXglxXxX
    .XXlXllxxXX
    .XxxXxxXXX
    ..XlxXXxX
    ..XxxxXX
    ...XXX
  )
  icon :grapes, %(
    .........kk..XX
    ..XXX...kSkXXllX
    .XlllxXknkXllxX
    .XXxllXnkXxxXX
    ...XXXkkBXXX
    ..BBB.BvvBBB
    .BvvVBVVjBvvB
    .BVjjBjjjBVjB
    ..BBBvVBBjjjB
    ..BvVBVjBvVB
    ..BVjBjjBVjB
    ...BBBvVBjB
    .....BVjBB
    .....BjjB
    ......BB
  )
  icon :windmill, %(
    .........kkkk
    .kk.....knSAk
    kSSk...knSAk
    khSSk.knSAk
    .khSSkrSnk
    ..khSkkmk
    ...kkgyk.kk
    ..knkkokknSk
    .knSkArAkSSSk
    knShkSASnkSSSk
    khSkASiSnnknnk
    kkkASAkASnk.k
    ..kASkmkSnk
    .kSSSkbkSnnk
    .kkkkkkkkkkk
  )
  icon :loaf, %(
    .......kkkkk
    .....kkhggyok
    ....khhoggoyok
    ...kgghgoyyyodk
    ..khhoyhyoyyodk
    .khgghoyyoyoddK
    khhygggooodddk
    kggoyygoooddk
    kygyyooooddk
    kyyooooddkk
    .koodddkk
    ..kkkkk
  )
  icon :apple, %(
    .......kk
    .......kMk.XXX
    .......knkXlllX
    ...kkkkkMxxXXX
    .kkffffkkkffpk
    kfFFffffRRRRRpk
    kfwhfRRRRRRRRpk
    kfwfRRRRRpppppk
    kffRRRRRRpppppk
    kRRRRRRRpppppPk
    .kRRRRRpppppPk
    .kffRRpppppPPk
    ..kRRppPPppPk
    ...kkkk.kkkk
  )
  icon :hen, %(
    ....kk.kk
    ...kffkffkk
    ...kffRffRfK
    ...kRppRppk
    ..kkkkkkkkkk
    .kwwwwwwwwwek
    kwwwwwwwwwweik
    kwBBwwwwwBBeik
    kwBBkkkkkBBeik
    kewkyggyykeeik
    keekkkoookeeik
    .kiikkkkkiiiK
    ..kkkRRpkkkK
    ....kRRpk
    .....kkk
  )
  icon :mug, %(
    ....kkkk
    .kkkwwwwkk
    kwewwwewwhk
    kweeeeeeeik
    kkkkkkkkkkkkkk
    kyggooyydokiik
    kyoSoooydokkkik
    kooyddoydok.kuk
    koygdodydok.kiK
    koygdodydokkuK
    koyododydokuK
    kyoooddddmkk
    kKeeiiiuuKK
    .kkkkkkkkk
  )
  icon :bottle, %(
    ....kkkkk
    ....kSMnk
    ...KaaTtTK
    ....KtDTK
    ....KaDTK
    ....KaDTK
    ..KKtRppKKK
    .KLtfRppppPK
    .KaBRRppppBK
    .KaBhgSSSSBK
    .KaBSXppXSBK
    .KaBSSppSSBK
    .KaBRppppPBK
    .KtBppppPPBK
    .KTTDDDDDDDK
    ..KKKKKKKKK
  )
  icon :winery, %(
    .KKK
    .kSnk
    KttTK....KKKKKK
    .KaTK....KwwwaK
    .KaTK....KaeetK
    KtppTK...KfRRpK
    KafRpK...KRRppK
    KafRpPK...KppK
    KaoptPK....KK
    KaSSSPK....KaK
    KaSpSPK....KaK
    KaSSSPK....KaK
    KtpPPPK..KKiKiKK
    KDDTTDK..KiaaaiK
    .KKKKK....KKKKK
  )
  icon :milk, %(
    ....kkkkkk
    ...kSSnnnmk
    ...KLLattTK
    ....KLatTK
    ....KewetK
    ...KLwweeaK
    ..KLwwwwweaK
    .KLawwwwwwetK
    .KLweewwweiaK
    .KLweBiiiBeaK
    .KLweBBeBBeaK
    .KLweeffeeiaK
    .KawwwweeiiTK
    .KttaaaaattTK
    ..KKKKKKKKKK
  )
  icon :hive, %(
    .....kkkk
    ...kkhggykk
    ..kggyyyoook
    .kkkkkkkkkkkk
    .khggyyyyoddk
    kkkkkkkkkkkkkk
    khggyyyyyooook
    kkkkkkkkkkkkkk
    kgyyykBBkooddk
    kkkkkBBBBkkkkk
    kyyyokBBkooodk
    kkkkkkkkkkkkkk
    .kMk......kMk
    .kkk......kkk
  )
  icon :flower, %(
    ....kkk
    ...kFffk
    .kkkFffkkk
    kFffRrrRffk
    kffRkgykffk
    .kkRkookRk
    .kFffRRffk
    .kffRkffRk
    ..kkkXkkk
    XX...X...XXX
    XlxX.X.XXllX
    .XlxXXXllxxX
    ..XxxXxxxXX
    ....XXX
    .....X
  )
  icon :herb, %(
    .....XXX
    ....XallX
    ....XlalX
    .XX.XllxX.XXX
    XllXXxlxXXltX
    XlllxXxXlllxX
    .XlllxXxxxXX
    ..XxxXXxXX
    .XX..XX..XXX
    XllXXxXXXllxX
    XlllxXllxxXX
    .XXxXxXXXX
    ...kgok
    ...knk
    ...kk
  )
  icon :tree, %(
    .....XXXX
    ...XXllxlXX
    ..XllxllllxX
    .XllxxllllxxX
    XlllxllxlxxXX
    XlxxxllxlxlllX
    XllxxxlxxxxxxX
    .XllxXxxXxxxX
    ..XXXnkXnXXX
    .....knnk
    .....kSnk
    .....knnk
    ....kSnMnk
    ..XXxXXXxxXX
    .XlxllllxxxXX
    .XXXXXXXXXXXX
  )

  # Civic and residential architecture. Roof colours and number of gables
  # identify houses even before the text label is drawn.
  icon :hall, %(
    ......kkkkkk
    ......kffRpk
    ......kmkkk
    .....kkkk
    ....kRffRk
    ...kRkkkkpk
    ..kkkhyyhkkk
    .kRpkyhhykkRk
    kRppkhyyhkpppk
    kkkkkkkkkkkkkk
    .kAwSnssnSAwk
    .kSwAkbbkSwSk
    .kSwSkbmkSwek
    kSSAAkkkkASSsk
    kkkkkkkkkkkkkk
  )
  icon :cottage, %(
    .....kk..kk
    ....khyk.kMk
    ...khyookkMk
    ..kgyoyoookk
    .kyooddyoddok
    kkkkSnnnnkkkkk
    ..kSSAAASssk
    ..kStkkSSkkk
    ..kSSAskknmk
    ..kSAssknymk
    ..kSSssknmmk
    ..kkkkkkkkkk
  )
  icon :house, %(
    ....kk...kkk
    ...kffk..kMk
    ..kffRRkkkMk
    .kfRppRRRRpk
    kfRkSnkppRpPk
    kkkAwASkkkkkkk
    .kSSiSASSSSSk
    .kSASSSSkkkSk
    .kkkknkkktkkk
    .kLikMkSSASSk
    .kttkMkknknsk
    .ksskMkknknsk
    .kkkkkkkkkkkk
  )
  icon :manor, %(
    ...kk......kk
    ..kLak....kDak
    .kLaTtk..ktTTtk
    kTTDTKTkkTDDTDK
    kkkSSkkTTkkSkkk
    .khtaSSSSSSaLk
    .khSSSALaSSAek
    .kSSnnSSSnnSsk
    kkkkkkkkkkkkkkk
    kLaKSnSSSSkLaKk
    kttknkmkknkttKk
    kSSknkMyknkSSkk
    ksskMkmMkMksskk
    kkkkkkkkkkkkkkk
  )
  icon :church, %(
    ......kk
    .....khyk
    ....kkookk
    .....kyyk
    ....kLeaak
    ...kiDiDtuk
    ...kkhyyhkk
    ....khbhhk
    .kkkkhyyhkkkk
    kttTTkSSkTtttK
    KKKKSSkkSSKKKK
    .khSnhkkhSnSk
    .kSAhkbMkhAsk
    .kSShkbMkhAsk
    .kkkkkkkkkkkk
  )
  icon :bell, %(
    .....kkkk
    .....kyok
    ...kkhggokk
    ..khyggooyok
    ..kgoggooydk
    ..kgyyoooodk
    ..kgyyyyoodk
    .kggooooooodk
    khhggyoooooodk
    kkkkkkkkkkkkkk
    khhgggyyyyyook
    kkkkkkkkkkkkkk
    .....kyok
    ......kk
  )
  icon :school, %(
    .kkkkk...kkkkk
    kewwwwkkkwwwwak
    keSSeewkwSSeeak
    kewwwwakawewwsk
    keMMSeakaSSSnsk
    keeeewekwwewesk
    keSSewekwSSeesk
    keweeSekaeSeask
    kiiSiewkeewiiik
    kkkkkkAkAkkkkkk
    .kRRppkkkpppRk
    .kkkkkkkkkkkkk
  )
  icon :slate, %(
    kkkkkkkkkkkkkk
    kSSSSSSSSSSssk
    knDDDDDDDDDDMk
    knDDwwDDiaDDMk
    knDwDDwDDDDDMk
    knDwwwwDaaaDMk
    knDwDDwDDDDDMk
    knDDDDDDwwDDMk
    kssnsssssnnnMk
    kkkkkkkkkkkkkk
    ..knk....knk
    ..kkk....kkk
  )
  icon :stone, %(
    ....KKKKK
    ..KKeweeiKK
    .KweeeeeiiuK
    .KweiuDuiiuK
    .KeiuDDDiiuK
    .KeiiuDiiiuK
    .KiiiuDiiuuK
    .KiuuuuuuuuK
    KKiiuuiiiiuKK
    KeiiiiiiiiuuK
    KuuuuuuuuuuDK
    KKKKKKKKKKKKK
  )
  icon :cross, %(
    .....KKKK
    ....KeeeiK
    ....KfRRpK
    ....KfRRpK
    KKKKKfRRpKKKKK
    KefRfRRRRffpiK
    KeRRRRRRRRpPiK
    KepppRRRpppPiK
    KKKKKfRRpKKKKK
    ....KfRRpK
    ....KRRppK
    ....KppppK
    ....KiiiiK
    .....KKKK
  )
  icon :chest, %(
    ...kkkkkkkkkk
    ..khhhyggyyook
    .kgSSSSSSSSSokk
    kkkkkkkkkkkkkMk
    kSSSsAAAAsskMnk
    kssnnKKKKnnkMnk
    kkkkkKweKkkkkkk
    kSSsnKiuKsnknMk
    knMnnKKKKnnknMk
    knnnnnnnnnnkMMk
    knsnnnsnsnnkMk
    kkkkkkkkkkkkk
  )
  icon :stall, %(
    ...kkkkkkkkkk
    ..kffwwfwwfRpk
    .kffRwwewwRfRpk
    kfRRwweeewRRppK
    kRppkeikkikpppK
    .kkk.KK..KKkkk
    .kMk.......kMk
    .kMk.kXXk..kMk
    .kMkfRRplXXkMk
    kSSSSSSSSSSSSSk
    kkkkkkkkkkkkkkk
    .kSnMsnMsnMsnk
    .kSnMsnMsnMsnk
    .kkkkkkkkkkkkk
  )
  icon :coin, %(
    ....kkkkkk
    ..kkhggyyykk
    .khggooooyyok
    .kggoggggyyok
    khgoohSSooyyok
    kggyohgmoygyok
    kgyoohSSooyyok
    kyyoohgmoyyook
    koyoohSSooyook
    .koyoooooyodk
    .kdoooyyyoddk
    ..kkodddddkk
    ....kkkkkk
  )
  icon :key, %(
    ........kkkk
    .......khgyok
    ......khgkkyok
    ......kgokkyok
    ......kyyyoyok
    .....khkokook
    ....khyk.kkk
    ...khyk
    ..khyk
    .khyyok
    khykkok
    kyok.kk
    .kyok
    ..kk
  )
  icon :tower, %(
    .KKK.KKK.KKK
    .KweKKweKKieK
    .KweiwweieiuK
    .KiuuuiuuuiuK
    ..KKKKKKKKKK
    ...KeiKKiiK
    ...KiuKKuuK
    ...KeeeeiiK
    ...KuuuiuuK
    ..KeiKKKKiuK
    ..KiuKMMKuuK
    .KeeiKnMKiuiK
    .KKKKKKKKKKKK
  )
  icon :shield, %(
    ......kk
    ...kkkggkkk
    kkkhggeeeggkkk
    khyekppfRpkeyk
    kygkpRfRRRpkok
    kyykpRfgRRpkok
    kyykpRggRRpkok
    .kykpfggoopkk
    .kykppggpppok
    ..kokpppppok
    ...kokppook
    ....kyyyok
    .....kyok
    ......kk
  )
  icon :mail, %(
    .KKKK....KKKK
    KweiuK..KeiiuK
    KweewiKKeeiiuK
    KiiieeweiiiiiK
    KiuKieieiiKuuK
    KKKKeuggiuKKKK
    ...KeuiiiuK
    ...KiieieuK
    ..KieuuiuiuK
    ..KuuiggiuuK
    ..KiiiuuiiuK
    ..KKKKKKKKKK
  )
  icon :helm, %(
    .....kkk
    ....kffRk
    ...kkpppkK
    ..KweeeiiuK
    .KweeiiiuuuK
    KweeiiiuuDDDk
    Kyyyyyyyyyyok
    KeeKKieKKDDuK
    KiiKKiuKKDDuK
    KiDKKuuKKuuDK
    KuukKiuKkuDDK
    .KuK.kk.KuDK
    ..kk....kkk
  )
  icon :flame, %(
    ......kk
    .....kffk
    .....kfRk
    ...kkRfRpk.k
    ..kffooookpk
    ..kRoooyoRpk
    .kRooogyooopk
    krdooghygyook
    kfoooghhhyoRk
    kRoyoohhhyopk
    kRoooghhhyoRk
    .kRoooyyoodk
    ..kRooooddk
    ...kkkkkkk
  )
  # Crafts, markets and services
  icon :log, %(
    .......kkkkk ......kSAAnMk .....kSSnnMMk ....knnssMMMk
    ...kSSnnMMMk ..kkkknMMMnk .kASAAkMnnk kASnnSSkMnk
    kAnkknskMk kSsnkSnkk kSSnnsnk .kkkkkk
  )
  icon :steak, %(
    .......kkkkk .....kkFFFffk ....kFFffRRffk ...kfRRRpppRfFk
    ..kffppRrwRpffk .kfRRpprewwrrfk kFRpppRRrwRppfk kffpRRRffRRRffk
    kRRpFffpRRppfk kfRRffFffRffk .kffRppfFffk ..kkkkkkkk
  )
  icon :crystal, %(
    ........KKK .......KLatK .......KatTK ..KK..KLatTK
    .KLaK.KattTK .KaatKLatTDK ..KatKatTTDKKK ..KttKttDDKLatK
    ...KtKTTDKLatK ...KiuuDKtTTK ..KiiDuiKTKK .KiuuuuiuDK
    .KDDDuuDDDK .KKKKKKKKKK
  )
  icon :anvil, %(
    ......KKKKKKKK ..KKKKweeeiiuK KKieeeiiiuiiuK KiiiuuuuuuuuDK
    .KDuuDDDDDuDDK ..KKKKuuuDDKK ......KiuuDK ......KiuuDK
    .....KiuuuuDK ...KKeeeeeeiuKK ...KuuuuuuuDDDk ...KKKKKKKKKKKK
  )
  icon :tools, %(
    .........KKK .......KKieK..K kk....KweiuKKiK kSMk..KiiueiiuK
    .kSnkkKuuiiiuK ..kSnKKiuKKKK ...kSKiuK ...KKiKKMk
    ..KiiuKSnMk .KiiuK.knnMk KuiiuK..kSnMk KuuDK....knMk
    .KKK......kk
  )
  icon :brush, %(
    ............kk ...........kSk ..........kSnk .........kSnk
    ........kSnk .......kSnk ......KweK .....KiiK
    ...kkKuK ..khysK .khgyok .kRyyok
    kffRRk kRppk kkkk
  )
  icon :fish, %(
    ........kkkk ........kddok .....kkkiiuukk .k..kLieiaaaatK
    ktkkLaattataaatK katLtaatttawBetK .KtaataattawwatK katatttLaaataaK
    KtkkaiuaaaaauK .K..KKKddodok ........kddk ........kkk
  )
  icon :dog, %(
    .kkkk....kkkk kMnnkkkkkkMMMk knnSAASSSSnnMk kMkASAAAASSkMk
    kmkASAAAAsskMk .kkSKwSSwKskk ..kSKwSSwKsk ..knSSAAssnk
    ..ksAeBBeeSk ..knAwBBeeSk ...knArffeK ....kkkffk .....kkkk
  )
  icon :coat, %(
    ..KKK....KKK .KttK.KKKKaaK KattKKLwKKattK KtTKtKeiKtaKtK
    KtTKtKiiKttKTK KTTKaKiuKttKDK KDDKtKgiKttKDK KKKKtKuuKtTKKK
    ...KtKgiKtTK ...KDKiiKTTK ..KtaKuuKttTK ..KtDKuuKTTDK ..KKKK..KKKKK
  )
  icon :gem, %(
    ...kkkkkkkk ..kLLaaatttk .kLewKaeKtTTk kLawKatttKTTTk
    kKKKaaaattKKKk .KaaKttttKttK ..KttKtTKttK ...KtKttKtK
    ....KtKTKK .....KtDK ......KK
  )
  icon :pot, %(
    ....ii...i ...i....i ....i....i .....kkkk
    ...KKieeiKK .KKwweeeeiiKK KKKKKKKKKKKKKK KwKKeeiiiiKKiK
    KKKweeiiiiuKKK ..KeeiiiuuuK ..KiuuuuuDuK ...KuuuuDDK
    ....KKKKKK
  )
  icon :soup, %(
    ....i....i ...i....i ....i....i ...kkkkkkkk
    .kSggfoyyxxkk kAgyoRyyoxyoSk kkkkkkkkkkkkkk kAknnSSSSsnkAk
    .kSnnnnnsnMMk ..ksnnnnmmMk ...kMnMMnMk ....kkkkkk
  )
  icon :bath, %(
    ...ii...ii ..i....i ...i....i .....LL...a
    ..LLLwewLLLaa .KwwwLaaLwweaK kkkkkkkkkkkkkk kSkSkkSSkkSnkk
    KiiiiiiiiiiuuK .knSknSSksnMk .knSknsnksnMk .KiuuuuuuuuuK
    ..knknnnknMk ..kkkkkkkkkk
  )
  icon :parcel, %(
    .....kkkkkk
    ..kkkSSggnnkk
    .kSSssyynnnnMk
    .ksssnSSnnMMMk
    .kAAsnnAAcMMMk
    .kssAAghssMMMk
    .ksssshgssMMMk
    .ksssshgssMMMk
    .ksssshgssMMck
    .knnnnyynMMck
    ..kkmmyymmkk
    ....kkkkkk
  )
  icon :supply_wagon, %(
    ......kkkk
    .....kgyynk
    ..kkkksAsnkkk
    .kSSgknyynsAk
    .knnyknsynnyk
    kkTTtttTTTTTk
    .kDDKKDDKKDDkkk
    ..kKiiKkiik...
    ..KiKKiKiKKiK
    ..KiKyiKiKyiK
    ..KiKKiKiKKiK
    ...KiiK.KiiK
    ....KK...KK
  )
  icon :satchel, %(
    .....kkkkk ....kSnnnMk ....knkkknk .kkkkkkkkkkkkk
    kSnnASSAAAAASnk knnnkSSSSSSSnMk knknksssssssnMk knknkkkyyykkkkk
    knknnMkyoykMnnk knknnMkkkkkMnMk kMknnMMMMMMMnnk .kkkkkkkkkkkkk
  )
  icon :feather, %(
    ..........KKKK ........KKwwwK .......KewweeK ......KewwwiiK
    .....KewwiiKK ....KwwwwweK ...KwwweiKK ...KeeiiuuiK
    ...KeeiKKKK ..KiiiK ..KiuK .KyuK .kyk kyk kk
  )
  icon :music, %(
    ....kkkkkkkkk ....khgyyyook ....kyodddddk ....kyokkkkok
    ....kyok..kok ....kyok..kok ....kyok..kok ....kyokkkkok
    ....kyokgyyok .kkkkyokyyyok khggyyokooook kgyyyookkkkk
    kyooook .kkkkk
  )
  icon :orb, %(
    ....KKKKK ..KKaaaLLKK .KaLwwwaaaaK .KtwLLtttTVK KataattVVVjjK
    KtaatVvvVVjjK KttTVvvVVjjjK .KttTVVVjjjK .KTTjjjjjjjK
    ..KKKKKKKKK ..kyyyggyok .kkyyyyyookk .kggggyyooook .kkkkkkkkkkk
  )
  icon :compass, %(
    .....kkkk ....khgyok .....kkkk ..KKKieeKKK
    .KieeeefeeuK KiieeeRfeeiuK KiiieRRpeiiuK KiiieRypiiiuK
    KiiiDtTiiiDuK KiuuDTuuuuDuK .KuDTuuuuuuK ..KKuuuuuKK
    ....KKKKK
  )
  icon :potion, %(
    ...kkkkkk ...kSnMMk ..KLLattTK ...KaaatK
    ...Ka..TK ...Ka..TK ..Kat..aTK .KaaxttxxtK
    KLawllxxxxtK KatlxllxlxtK KttlllxxxxTK KttxxxxxxTTK
    .KTTTTTTTTK ..KKKKKKKK
  )
  icon :ribbon, %(
    ..kkkk..kkkk .kFffRk.kFfRk kFffpRkkRffRpk kffRppffpRRppk
    kRRppkRRkpRppk .kppkkppkkppk ..kkkRffRkkk ...kRfkkfRk
    ..kffk..kRpk ..kfRk..kffpk .kfRpk..kffpk .kfRk....kkpk .kk........kk
  )
  icon :bear, %(
    .kkk....kkk ksnMkkkkMnnk knnSSSSSSnnk .knBnssnBnk .knSABBAAsk
    ..knAAASnk .kkkyyyokkk kSsnnMMsnnsk ksnkSnSSknnk
    .kkkSSSSkkk .ksknnnnksk kSSnkkkkSnsk kSnnk..knnsk .kkk....kkk
  )
  icon :antlers, %(
    k...k......k...k kSkkSk....kSkkSk kAk.Sk....kSk.kS kkSkSk....kSkSk
    .kkSkSk..kSkSk .kkkSSk..kSSkk .kSSknnkkknnSSk ..kkSSSSSSSnkk
    ....kBSssBnk ....knSSsnMk .....knASnk .....kABBAk ......kkkk
  )
end

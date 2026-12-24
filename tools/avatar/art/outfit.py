"""옷, 장갑, 부츠, 비니, 데크 틀, 바인딩. 모두 40x46 캐릭터 격자 위의 같은 원점에 겹친다.

역할 글자(색은 build_items.py의 색 조합이 정한다)
  o 외곽선(본색을 진하게)  l 밝은 면(왼쪽 위 빛)  m 본색  d 그림자, 솔기, 주름  a 포인트색  A 포인트 그림자  z 지퍼, 밝은 줄
  비니: h 광택, d 오른쪽 그림자와 뜨개 결   고글: f 테  l 렌즈  L 렌즈 반사  D 렌즈 아래  s 끈   방울: c 방울  C 방울 외곽선
"""

# ---------------------------------------------------------------- 자켓, 바지, 부츠, 장갑, 고글
JACKETS = {
    # 패딩: 퀼팅 칸마다 위는 밝고 아래 솔기는 어둡게, 목 뒤로 부푼 깃, 손난로 주머니 트임
    "puffer": (0, 29, [
        "...........ooo............ooo",
        "..........oollmmmmmzmmmmmmddoo",
        ".........oollmmmmmmzmmmmmmmddoo",
        "........oodddddddddzddddddddddoo",
        "........oollmolllllzllllllomddoo",
        "........oommmommmmmzmmmmmmodddoo",
        "........oodddodddddzddddddodddoo",
        "........oooooollmmmzmmmmmdoooooo",
        "............oomommmzmmmomdoo",
        "............oodddddzddddddoo",
        "............oooooooooooooooo",
    ]),
    # 아노락: 어깨 배색, 반 지퍼 손잡이, 캥거루 주머니, 조임끈 끝
    "anorak": (0, 29, [
        "...........ooo............ooo",
        "..........ooaaaaaaazaaaaaaAAoo",
        ".........ooaaaaaaaaoaaaaaaaAAoo",
        "........oollmmmmmmmmmmmmmmddddoo",
        "........oollmommmmmmdmmmmmomddoo",
        "........oommmomoooooooooomomddoo",
        "........oommmoodmmmmmmmmdoomddoo",
        "........ooooooommmmmmmmmmooooooo",
        "............oomoooooooooomoo",
        "............ooaaoaaaaaaoaAoo",
        "............oooooooooooooooo",
    ]),
    # 오버핏 롱 자켓: 세운 깃, 접힌 주름, 플랩 주머니와 그 아래 그림자
    "long": (0, 29, [
        "............oo............oo",
        "..........ooollmmmmzmmmmmddooo",
        ".........oollmmmmmmzmmmmmmdddoo",
        "........oollmmmmmmmzmmmmmmmdddoo",
        "........oolmmommmmmzmmmmmmomddoo",
        "........oolmmommdmmzmmmmmmomddoo",
        "........oommmommmmmzmmmdmmodddoo",
        "........oooooommmmmzmmmmmmoooooo",
        "...........oomoooomzmoooomdoo",
        "...........oommdmmmzmmmmmmdoo",
        "..........oollmmmmmzmmmmmmmdoo",
        "..........oooooooooooooooooooo",
    ]),
    # 스키 자켓: 몸에 붙는 핏, 가슴 배색 띠 두 줄, 허리 밴드
    "ski": (0, 29, [
        "............oo............oo",
        "..........ooollmmmmzmmmmmddooo",
        ".........oollmmmmmmzmmmmmmdddoo",
        "........ooaaaaaaaaazaaaaaaaaAAoo",
        "........ooAAAoAAAAAzAAAAAAoAAAoo",
        "........oolmmommmmmzmmmmmmomddoo",
        "........oommmommmmdzmmmmmmodddoo",
        "........oooooommmmmzmmmmmdoooooo",
        "............oolmmmmzmmmmmdoo",
        "............oodddddzddddddoo",
        "............oooooooooooooooo",
    ]),
}

PANTS = {
    # 일자 팬츠: 왼쪽 위 빛, 무릎 주름
    "straight": (0, 38, [
        "...........oollmmmmmmmmmmddoo",
        "...........oolmmmmmmmdmmmddoo",
        "...........oolmmmdmoommmdmdoo",
        "..........oolmmmmdmoommdmmddoo",
        "..........ooooooooo..ooooooooo",
    ]),
    # 와이드: 밑단이 넓어져 부츠 윗부분을 덮는다
    "wide": (0, 38, [
        "...........oollmmmmmmmmmmddoo",
        "...........oolmmmmmmmdmmmddoo",
        "..........oolmmmmdmoommdmmddoo",
        ".........oolmmmmmdo..ommdmmmddoo",
        "........oolmmmmmmdo..ommmdmmmddoo",
        "........ooooooooooo..oooooooooooo",
    ]),
    # 카고: 허벅지 바깥 주머니 덮개와 주머니
    "cargo": (0, 38, [
        "...........oollmmmmmmmmmmddoo",
        "...........oolmmmmmmmdmmmddoo",
        "...........ooooomdmoomdmooooo",
        "..........ooldddmmmoommmddddoo",
        "..........ooooooooo..ooooooooo",
    ]),
    # 스키 팬츠: 좁은 다리, 바깥쪽 배색 줄
    "ski": (0, 38, [
        "...........oollmmmmmmmmmmddoo",
        "...........oolmmmmmmmdmmmddoo",
        "............ooammmmoommmmaoo",
        "............ooammmdoommmdaoo",
        "............ooooooo..ooooooo",
    ]),
}

BOOTS = {
    # 스노보드 부츠: 둥근 앞코, 옆 다이얼, 밝은 윗면
    "snowboard": (0, 42, [
        "..........ommmmmmmo..ommmmmmmo",
        ".........oolmmmammo..ommammmddo",
        "........oolmmmmmddo..ommmmmmddoo",
        "........ooooooooooo..ooooooooooo",
    ]),
    # 스키 부츠: 단단한 셸에 버클 두 줄
    "ski": (0, 40, [
        "..........oommmmmoo..oommmmmoo",
        "..........oaaaaaaAo..oaaaaaaAo",
        "..........olmmmmmdo..ommmmmmdo",
        ".........oolmmmmmdo..ommmmmmmdo",
        "........ooaaaaaaaAo..oaaaaaaaaAo",
        "........ooooooooooo..ooooooooooo",
    ]),
}

GLOVES = {
    # 벙어리 장갑: 손목 배색 밴드, 엄지 선
    "mitt": (0, 35, [
        ".......oaaaaao............oaaaaao",
        "......oolmmmmoo..........oommmmmoo",
        "......olmmmmdmo..........omdmmmmdo",
        "......ommmmmddo...........oddmmmmo",
        ".......oooooo...............oooooo",
    ]),
    # 다섯 손가락 장갑: 손가락 사이 선과 울퉁불퉁한 손끝
    "glove": (0, 35, [
        ".......oaaaaao............oaaaaao",
        "......oolmmmmoo..........oommmmmoo",
        "......olmmmmmdo..........odmmmmmdo",
        "......omdmdmdmo..........omdmdmddo",
        ".......oo.o.oo.............oo.o.ooo",
    ]),
}

GOGGLES = {
    # 고글: 이마(또는 비니 접단) 위에 걸친다. 끈은 머리 옆까지만 보이고 뒤로 넘어간다.
    "goggle": (0, 10, [
        ".........ffffffffffffffffffffff",
        ".......ssfLLlllllllfflllllllllfss",
        ".......ssfLllllllllffllllllllLfss",
        ".......ssfDDlllllllfflllllllDDfss",
        ".........ffffffffff..ffffffffff",
    ]),
}

# ---------------------------------------------------------------- 비니
BEANIES = {
    # 커프 비니: 둥근 돔과 골지 접단
    "cuff": (0, 0, [
        ".............oooooooooooooo",
        "..........oommmmmmmmmmmmmdddoo",
        "........oommmmmmmmmmmmmmmmmdddoo",
        "......oommhhmmmmmmmmmmmmmmmdddddoo",
        ".....oomhhmmmmmmmmmmmmmmmmmmdddddoo",
        "....oomhmmmmmmmdmmmmmmdmmmmmddddddoo",
        "....oommmmmmmmmdmmmmmmdmmmmmmdddddoo",
        "...oommmmmmmmmmdmmmmmmdmmmmmdddddddoo",
        "...oommmmmmmmmmdmmmmmmdmmmmmmddddddoo",
        "...oommmmmmmmmmdmmmmmmdmmmmmmddddddoo",
        "..oooooooooooooooooooooooooooooooooooo",
        "..oommommmommommmommommmommommmommomoo",
        "..oommommmommommmommommmommommmommomoo",
        "..oommommmommommmommommmommommmommoooo",
        "...oooooooooooooooooooooooooooooooooo",
    ]),
    # 방울 비니: 돔이 낮고 꼭대기에 방울
    "pompom": (0, 0, [
        ".................CCCCC",
        "...............CCcccccC",
        "...............CcccccCC",
        "...........ooooCCCCCCooooo",
        "........ooommmmmmmmmmmmmmdddoo",
        "......oommhhmmmmmmmmmmmmmmdddddoo",
        ".....oomhhmmmmdmmmmmmdmmmmmmddddoo",
        "....oomhmmmmmmmdmmmmmmdmmmmmddddddoo",
        "...oommmmmmmmmmdmmmmmmdmmmmmdddddddoo",
        "...oommmmmmmmmmdmmmmmmdmmmmmmddddddoo",
        "..oooooooooooooooooooooooooooooooooooo",
        "..oommommmommommmommommmommommmommomoo",
        "..oommommmommommmommommmommommmommomoo",
        "..oommommmommommmommommmommommmommoooo",
        "...oooooooooooooooooooooooooooooooooo",
    ]),
    # 피셔맨 비니: 짧아서 귀 위에 얹힌다. 옆머리가 접단 아래로 나온다.
    "fisherman": (0, 3, [
        "..............oooooooooooo",
        "...........oommmmmmmmmmmmddoo",
        ".........oomhhmmmmmmmmmmmmdddoo",
        "........oomhmmmdmmmmmmdmmmmmddoo",
        "........oommmmmdmmmmmmdmmmmmddoo",
        "......oooooooooooooooooooooooooooo",
        "......oomommommommommommommommoo",
        "......oomommommommommommommoomoo",
        "......oooooooooooooooooooooooooooo",
    ]),
}

# ---------------------------------------------------------------- 데크 틀과 바인딩
# 데크는 몸 뒤 왼쪽에 세워 두고 왼손으로 잡는다. 위 열 줄은 몸 쪽으로 한 칸 기울었다.
# m 칸에 사진에서 줄인 데크 그래픽이 들어가고, o 칸은 바로 안쪽 색을 진하게 해서 칠한다.
DECK = (0, 15, [
    "...oooo",
    "..ommmmo",
    ".ommmmmmo",
    ".ommmmmmo",
    ".ommmmmmo",
    ".ommmmmmo",
    ".ommmmmmo",
    ".ommmmmmo",
    ".ommmmmmo",
    ".ommmmmmo",
    ".ommmmmmo",
    "ommmmmmo",
    "ommmmmmo",
    "ommmmmmo",
    "ommmmmmo",
    "ommmmmmo",
    "ommmmmmo",
    "ommmmmmo",
    "ommmmmmo",
    "ommmmmmo",
    "ommmmmmo",
    "ommmmmmo",
    "ommmmmmo",
    "ommmmmmo",
    "ommmmmmo",
    "ommmmmmo",
    "ommmmmmo",
    "ommmmmmo",
    "ommmmmmo",
    ".ommmmo",
    "..oooo",
])

# 바인딩 두 개(앞발, 뒷발). 스트랩은 본색, 아래 베이스는 그림자색.
BINDING = (0, 28, [
    ".oooooo",
    "ommmmmmo",
    ".oddddo",
    "........",
    "........",
    "........",
    "........",
    "........",
    "........",
    "........",
    ".oooooo",
    "ommmmmmo",
    ".oddddo",
])

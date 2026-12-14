"""옷, 장갑, 부츠, 비니, 데크 틀, 바인딩. 모두 40x46 캐릭터 격자 위의 같은 원점에 겹친다.

역할 글자(색은 build_items.py의 색 조합이 정한다)
  o 외곽선(본색을 진하게)  m 본색  d 그림자(오른쪽)  a 포인트색  A 포인트 그림자  z 지퍼, 밝은 줄
  비니: h 광택   고글: f 테  l 렌즈  L 렌즈 반사  D 렌즈 아래  s 끈   방울: c 방울  C 방울 외곽선
"""

# ---------------------------------------------------------------- 자켓 (스노보드 3, 스키 1)
JACKETS = {
    # 패딩: 가로 퀼팅 줄 두 개, 가운데 지퍼
    "puffer": (0, 30, [
        "..........ooommmmmmzmmmmmddooo",
        ".........oommmmmmmmzmmmmmmdddoo",
        "........oommmmmmmmmzmmmmmmmdddoo",
        "........oodddoddddmzdddddddoddoo",
        "........oommmommmmmzmmmmmmomddoo",
        "........oommmommmmmzmmmmmmomddoo",
        "........oooooodddddzddddddoooooo",
        "............oommmmmzmmmmmdoo",
        "............oommmmmzmmmmmdoo",
        "............oooooooooooooooo",
    ]),
    # 아노락: 어깨 배색, 반 지퍼, 캥거루 주머니, 밑단 조임끈. 목 뒤로 후드가 보인다.
    "anorak": (0, 29, [
        "...........ooo............ooo",
        "..........ooaaaaaaazaaaaaaAAoo",
        ".........ooaaaaaaaaoaaaaaaaAAoo",
        "........oommmmmmmmmmmmmmmmmdddoo",
        "........oommmommmmmmmmmmmmomddoo",
        "........oommmomoooooooooomomddoo",
        "........oommmoodmmmmmmmmdoomddoo",
        "........ooooooommmmmmmmmmooooooo",
        "............oomoooooooooomoo",
        "............ooaaaaaaaaaaaAoo",
        "............oooooooooooooooo",
    ]),
    # 오버핏 롱 자켓: 세운 깃, 허벅지까지 내려오는 기장, 플랩 주머니
    "long": (0, 29, [
        "............oo............oo",
        "..........ooommmmmmzmmmmmddooo",
        ".........oommmmmmmmzmmmmmmdddoo",
        "........oommmmmmmmmzmmmmmmmdddoo",
        "........oommmommmmmzmmmmmmomddoo",
        "........oommmommmmmzmmmmmmomddoo",
        "........oommmommmmmzmmmmmmomddoo",
        "........oooooommmmmzmmmmmmoooooo",
        "...........oomoooomzmoooomdoo",
        "...........oommmmmmzmmmmmmdoo",
        "..........oommmmmmmzmmmmmmmdoo",
        "..........oooooooooooooooooooo",
    ]),
    # 스키 자켓: 몸에 붙는 핏, 가슴 배색 띠, 허리 밴드
    "ski": (0, 29, [
        "............oo............oo",
        "..........ooommmmmmzmmmmmddooo",
        ".........oommmmmmmmzmmmmmmdddoo",
        "........ooaaaaaaaaazaaaaaaaaAAoo",
        "........ooAAAoAAAAAzAAAAAAoAAAoo",
        "........oommmommmmmzmmmmmmomddoo",
        "........oommmommmmmzmmmmmmomddoo",
        "........oooooommmmmzmmmmmmoooooo",
        "............oommmmmzmmmmmdoo",
        "............oodddddzddddddoo",
        "............oooooooooooooooo",
    ]),
}

# ---------------------------------------------------------------- 바지 (스노보드 3, 스키 1)
PANTS = {
    "straight": (0, 38, [
        "...........oommmmmmmmmmmmmdoo",
        "...........oommmmmmmmmmmmmdoo",
        "...........oommmmmmoommmmmdoo",
        "..........oommmmmmmoommmmmmdoo",
        "..........ooooooooo..ooooooooo",
    ]),
    # 와이드: 밑단이 넓어져 부츠 윗부분을 덮는다
    "wide": (0, 38, [
        "...........oommmmmmmmmmmmmdoo",
        "...........oommmmmmmmmmmmmdoo",
        "..........oommmmmmmoommmmmmdoo",
        ".........oommmmmmmo..ommmmmmddoo",
        "........oommmmmmmmo..ommmmmmmddoo",
        "........ooooooooooo..oooooooooooo",
    ]),
    # 카고: 허벅지 바깥쪽 주머니
    "cargo": (0, 38, [
        "...........oommmmmmmmmmmmmdoo",
        "...........oommmmmmmmmmmmmdoo",
        "...........oooommmmoommmoodoo",
        "..........oomddmmmmoommmddmdoo",
        "..........ooooooooo..ooooooooo",
    ]),
    # 스키 팬츠: 좁은 다리, 바깥쪽 배색 줄
    "ski": (0, 38, [
        "...........oommmmmmmmmmmmmdoo",
        "...........oommmmmmmmmmmmmdoo",
        "............oommmmmoommmmdoo",
        "............ooammmmoommmmaoo",
        "............ooooooo..ooooooo",
    ]),
}

# ---------------------------------------------------------------- 부츠 (스노보드 1, 스키 1)
BOOTS = {
    # 스노보드 부츠: 둥근 앞코, 옆에 다이얼
    "snowboard": (0, 42, [
        "..........ommmmmmmo..ommmmmmmo",
        ".........oommmammdo..omammmmddo",
        "........oommmmmmddo..ommmmmmmdoo",
        "........ooooooooooo..ooooooooooo",
    ]),
    # 스키 부츠: 단단한 셸에 버클 두 줄, 바지가 좁으면 정강이까지 보인다
    "ski": (0, 40, [
        "..........oommmmmoo..oommmmmoo",
        "..........oaaaaaado..oaaaaaado",
        "..........ommmmmmdo..ommmmmmdo",
        ".........oommmmmmdo..ommmmmmmdo",
        "........ooaaaaaaado..oaaaaaaaaoo",
        "........ooooooooooo..ooooooooooo",
    ]),
}

# ---------------------------------------------------------------- 장갑. 왼손은 데크를 잡고 있어 데크 오른쪽 가장자리를 덮는다.
GLOVES = {
    # 벙어리 장갑: 손목 배색 밴드, 몸 쪽으로 엄지
    "mitt": (0, 35, [
        ".......oaaaaao............oaaaaao",
        "......oommmmmmo..........ommmmmmoo",
        "......ommmmmdmo..........omdmmmmdo",
        "......ommmmmddo...........oddmmmmo",
        ".......oooooo...............oooooo",
    ]),
    # 다섯 손가락 장갑: 손끝이 갈라져 있다
    "glove": (0, 35, [
        ".......oaaaaao............oaaaaao",
        "......oommmmmmo..........ommmmmmoo",
        "......ommmmmmmo..........ommmmmmdo",
        "......omdmdmdmo..........omdmdmddo",
        ".......o.o.o.o............o.o.o.oo",
    ]),
}

# ---------------------------------------------------------------- 비니
BEANIES = {
    # 커프 비니: 둥근 돔과 골지 접단
    "cuff": (0, 0, [
        ".............oooooooooooooo",
        "..........ooommmmmmmmmmmmmmooo",
        "........oommmmmmmmmmmmmmmmmmmooo",
        "......oommhhmmmmmmmmmmmmmmmmmmoooo",
        ".....oomhhmmmmmmmmmmmmmmmmmmmmooooo",
        "....oomhmmmmmmmmmmmmmmmmmmmmmmoooooo",
        "....oommmmmmmmmmmmmmmmmmmmmmmmoooooo",
        "...oommmmmmmmmmmmmmmmmmmmmmmmmooooooo",
        "...oommmmmmmmmmmmmmmmmmmmmmmmmooooooo",
        "...oommmmmmmmmmmmmmmmmmmmmmmmmmoooooo",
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
        "........oooommmmmmmmmmmmmmoooo",
        "......oommhhmmmmmmmmmmmmmmmmmoooo",
        ".....oomhhmmmmmmmmmmmmmmmmmmmmoooo",
        "....oomhmmmmmmmmmmmmmmmmmmmmmmoooooo",
        "...oommmmmmmmmmmmmmmmmmmmmmmmmooooooo",
        "...oommmmmmmmmmmmmmmmmmmmmmmmmmoooooo",
        "..oooooooooooooooooooooooooooooooooooo",
        "..oommommmommommmommommmommommmommomoo",
        "..oommommmommommmommommmommommmommomoo",
        "..oommommmommommmommommmommommmommoooo",
        "...oooooooooooooooooooooooooooooooooo",
    ]),
    # 피셔맨 비니: 짧아서 귀 위에 얹힌다. 옆머리가 접단 아래로 나온다.
    "fisherman": (0, 3, [
        "..............oooooooooooo",
        "...........ooommmmmmmmmmmmooo",
        ".........oomhhmmmmmmmmmmmmmmmoo",
        "........oomhmmmmmmmmmmmmmmmmmmoo",
        "........oommmmmmmmmmmmmmmmmmmooo",
        "......oooooooooooooooooooooooooooo",
        "......oomommommommommommommommoo",
        "......oomommommommommommommoomoo",
        "......oooooooooooooooooooooooooooo",
    ]),
    # 고글 비니: 커프 비니 접단 위에 고글을 걸쳤다
    "goggle": (0, 0, [
        ".............oooooooooooooo",
        "..........ooommmmmmmmmmmmmmooo",
        "........oommmmmmmmmmmmmmmmmmmooo",
        "......oommhhmmmmmmmmmmmmmmmmmmoooo",
        ".....oomhhmmmmmmmmmmmmmmmmmmmmooooo",
        "....oomhmmmmmmmmmmmmmmmmmmmmmmoooooo",
        "....oommmmmmmmmmmmmmmmmmmmmmmmoooooo",
        "...oommmmmmmmmmmmmmmmmmmmmmmmmooooooo",
        "...oommmmmmmmmmmmmmmmmmmmmmmmmooooooo",
        "...oommmmmmmmmmmmmmmmmmmmmmmmmmoooooo",
        "..ooooooofffffffffffffffffffffffooooooo",
        "..oossssfLLlllllllffllllllllllfssssoo",
        "..oossssfLllllllllfflllllllllLfssssoo",
        "..oossssfDDlllllllffllllllllDDfssssoo",
        "...ooooooffffffffffffffffffffffoooooo",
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

"""기본 몸과 얼굴. 40x46 격자, 1.6등신, 머리가 몸의 1.5배. 빛은 왼쪽 위, 그림자는 오른쪽에만 둔다.

역할 글자
  x 피부 외곽선  s 피부  S 피부 그림자  b 볼(피부톤을 따라 바뀜)
  e 눈과 입  y 눈썹  w 흰색(눈 반짝임, 티셔츠)  n 눈 반사광  g 티셔츠 그림자
  q 티셔츠와 반바지 외곽선  p 반바지
"""

BODY = (0, 0, [
    "........................................",
    "........................................",
    "........................................",
    "........................................",
    "........................................",
    "........................................",
    "........................................",
    "........................................",
    "...............xxxxxxxxxx...............",
    "............xxxxxxxxxxxxxxxx............",
    "..........xxsssssssssssssssSxx..........",
    ".........xxssssssssssssssssSSxx.........",
    "........xxsssssssssssssssssSSSxx........",
    ".......xxsssssssssssssssssssSSSxx.......",
    ".......xxsssssssssssssssssssSSSxx.......",
    ".......xxsssssssssssssssssssSSSxx.......",
    ".......xxsssssssssssssssssssSSSxx.......",
    "......xxssssssssssssssssssssSSSSxx......",
    "......xxssssssssssssssssssssSSSSxx......",
    "......xxssssssssssssssssssssSSSSxx......",
    "......xxssssssssssssssssssssSSSSxx......",
    "......xxssssssssssssssssssssSSSSxx......",
    "......xxssssssssssssssssssssSSSSxx......",
    "......xxssssssssssssssssssssSSSSxx......",
    "......xxsssssssssssssssssssSSSSSxx......",
    ".......xxsssssssssssssssssSSSSSxx.......",
    "........xxSsssssssssssssSSSSSSxx........",
    "..........xxSSssssssssSSSSSSxx..........",
    "...........xxxxxxxxxxxxxxxxxx...........",
    "..............xxxxxxxxxxxx..............",
    "...........qqqwwwwwwSSSSwwwqqq..........",
    "..........qqwwwwwwqSSqwwwwwgqq..........",
    ".........qqwwwwwwwwqqwwwwwwwgqq.........",
    ".........qqwwqwwwwwwwwwwwgqwgqq.........",
    ".........qqwwqwwwwwwwwwwwgqwgqq.........",
    ".........qqqqqwwwwwwwwwwwgqqqqq.........",
    ".........xxssqwwwwwwwwwwwgqsSxx.........",
    ".........xxssqwwwwwwwwwwggqsSxx.........",
    "..........xxxqqqqqqqqqqqqqqxxx..........",
    "............qqpppppppppppppqq...........",
    "............qqppppppqpppppppqq..........",
    "............qqqqqqqqqqqqqqqqqq..........",
    ".............xxssxx...xxsSxx............",
    ".............xxssxx...xxsSxx............",
    "............xxsssxx...xxssSxx...........",
    "............xxxxxxx...xxxxxxx...........",
])

# 얼굴은 x 9..30, y 16..26. 눈썹(y 16..17), 눈(y 18..23), 볼과 입(y 23..26).
# 얼굴이 1칸 왼쪽으로 돌아 있어 오른쪽 볼이 한 줄 아래에 있다. 앞머리가 내려오는 머리는 눈썹을 덮는다.
FACES = {
    # 기본: 순한 아치 눈썹, 반짝임 두 개인 동그란 눈, 작게 웃는 입
    "simple": (9, 16, [
        ".yyyy..........yyyy...",
        "......................",
        "..eeee.........eeee...",
        ".ewweee.......ewweee..",
        ".ewweee.......ewweee..",
        ".eeeene.......eeeene..",
        "..eeee.........eeee...",
        "bb....................",
        "bb.......e...e......bb",
        "..........eee.......bb",
        "......................",
    ]),
    # 웃는 얼굴: 높이 올라간 눈썹, 반달 눈, 크게 벌린 입과 혀
    "smile": (9, 16, [
        ".yyy............yyy...",
        "......................",
        "......................",
        "..eeee.........eeee...",
        ".ee..ee.......ee..ee..",
        ".e....e.......e....e..",
        "......................",
        "bb....................",
        "bb.......eeeee......bb",
        ".........ebbbe......bb",
        "..........eee.........",
    ]),
    # 윙크: 왼쪽 눈은 뜨고 오른쪽 눈은 < 모양으로 감는다. 오른쪽 눈썹이 기울고 혀를 내민다.
    "wink": (9, 16, [
        "..yyy..........yy.....",
        "................yyy...",
        "..eeee................",
        ".ewweee...........ee..",
        ".ewweee.........ee....",
        ".eeeene.......ee......",
        "..eeee..........ee....",
        "bb................ee..",
        "bb.......eeee.......bb",
        "..........bbb.......bb",
        "...........b..........",
    ]),
    # 시크한 얼굴: 곧고 안쪽이 내려간 눈썹, 위 눈꺼풀이 덮은 가는 눈, 일자 입, 옅은 볼
    "cool": (9, 16, [
        "..yyyy.........yyyy...",
        "......y.......y.......",
        "......................",
        ".eeeeeee.....eeeeeee..",
        ".eewwnee.....eewwnee..",
        "..eeeee.......eeeee...",
        "......................",
        ".b....................",
        ".b.......eeee.......b.",
        "....................b.",
        "......................",
    ]),
}

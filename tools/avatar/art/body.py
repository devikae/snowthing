"""기본 몸과 얼굴. 40x46 격자, 1.6등신, 머리가 몸의 1.5배. 빛은 왼쪽 위, 그림자는 오른쪽에만 둔다.

역할 글자
  x 피부 외곽선  s 피부  S 피부 그림자  b 볼(피부톤을 따라 바뀜)
  e 눈과 입  w 흰색(눈 반짝임, 티셔츠)  n 눈 반사광  g 티셔츠 그림자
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

# 얼굴은 x 9..30, y 18..26. 얼굴이 1칸 왼쪽으로 돌아 있어 오른쪽 볼이 한 줄 아래에 있다.
FACES = {
    "simple": (9, 18, [
        "..eeee.........eeee...",
        ".ewweee.......ewweee..",
        ".ewweee.......ewweee..",
        ".eeeene.......eeeene..",
        "..eeee.........eeee...",
        "bb....................",
        "bb.......eeee.......bb",
        "..........bb........bb",
        "......................",
    ]),
    # 웃는 눈: 위로 볼록한 눈매, 입꼬리가 올라간 입
    "smile": (9, 18, [
        "......................",
        "..eeee.........eeee...",
        ".ee..ee.......ee..ee..",
        ".e....e.......e....e..",
        "......................",
        "bb....................",
        "bb.......e...e......bb",
        "..........eee.......bb",
        "......................",
    ]),
    # 윙크: 왼쪽 눈은 뜨고 오른쪽 눈은 감는다. 혀를 살짝 내민 입
    "wink": (9, 18, [
        "..eeee................",
        ".ewweee...............",
        ".ewweee........eeee...",
        ".eeeene.......ee..ee..",
        "..eeee........e....e..",
        "bb....................",
        "bb.......eeee.......bb",
        "..........bbb.......bb",
        "...........b..........",
    ]),
    # 졸린 눈: 위 눈꺼풀이 반쯤 덮고 입은 작게 다문다
    "sleepy": (9, 18, [
        "......................",
        "......................",
        "eeeeeee......eeeeeee..",
        ".eewnee.......eewnee..",
        "..eeee.........eeee...",
        "bb....................",
        "bb........ee........bb",
        "....................bb",
        "......................",
    ]),
}

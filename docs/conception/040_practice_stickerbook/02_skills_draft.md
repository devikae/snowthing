# 연습 스티커북 기술과 팁 초안 (IKA-124, 2026-11-30)

연습 스티커북(`/practice`)에 넣을 기술 목록과 기술마다 보여줄 팁 3줄 초안이다. 사용자가 검수하고 고친 뒤, 확정한 목록을 마이그레이션의 초기 데이터(`practice_skill` INSERT)로 넣는다. 종목은 보드(`BOARD`)와 스키(`SKI`) 두 개이고, 종목마다 라이딩(`RIDING`), 트릭(`TRICK`), 파크(`PARK`) 세 갈래로 나눴다. 트릭은 평지와 슬로프에서 하는 그라운드 트릭이고, 파크는 킥커, 박스, 레일, 그랩이다. 갈래 안에서는 쉬운 기술부터 어려운 기술 순서로 놓았다. `code`는 파일 전체에서 겹치지 않고, 스키 기술은 `SKI_`로 시작한다. `code`는 한 번 넣으면 바꾸지 않는다. 팁 끝의 괄호는 갈래별 참고 자료 번호다.

## 보드 라이딩 (BOARD RIDING)

| 순서 | code | 이름 | 팁 1 | 팁 2 | 팁 3 |
|---|---|---|---|---|---|
| 1 | `HEELSIDE_SLIP` | 힐사이드 슬립 | 발목을 굽혀 체중을 뒤꿈치 엣지에 싣는다. (R1) | 토 엣지를 아주 천천히 내리면서 미끄러지는 속도를 조절한다. (R1) | 무릎은 운동할 때처럼 살짝 굽힌 채로 둔다. (R1) |
| 2 | `TOESIDE_SLIP` | 토사이드 슬립 | 발목을 굽혀 체중을 발끝 엣지에 싣는다. (R1) | 두 발에 체중을 고르게 나눠 싣는다. (R1) | 멈출 때는 산 위쪽을 보고 어깨를 경사와 나란히 맞춘다. (R2) |
| 3 | `FALLING_LEAF` | 낙엽 | 가려는 쪽 아래에 목표물을 하나 정하고 그쪽을 본다. (R2) | 가려는 쪽 발로 체중을 천천히 옮겨 그 방향으로 미끄러진다. (R1) | 속도가 붙기 전에 체중을 가운데로 되돌려 슬립으로 멈춘다. (R1, R2) |
| 4 | `PENDULUM` | 펜듈럼 | 상체를 돌려 가려는 쪽 어깨가 산 아래를 향하게 한다. (R3) | 엣지를 바꾸지 않고 처음 엣지에 계속 힘을 준다. (R3) | 속도를 줄일 때는 상체를 경사 정면으로 되돌리고 두 발 힘을 고르게 한다. (R3) |
| 5 | `BEGINNER_TURN` | 비기너 턴 | 턴을 시작할 때 체중을 앞발에 싣는다. (R1, R4) | 머리, 어깨, 골반을 함께 돌려 앞손이 반대편을 가리킬 때까지 돈다. (R4) | 뒤로 기대면 보드가 잘 안 돌아가니 체중을 앞쪽에 둔다. (R4) |
| 6 | `PROGRESSIVE_TURN` | 프로그레시브 S턴 | 보드가 향하는 방향과 몸이 내려가는 방향이 같아질 때 엣지를 바꾼다. (R5) | 엣지를 바꾸기 전에 미끄러짐을 잡아 보드를 경사 가로로 보낸다. (R5) | 시선은 앞어깨 너머로 두고, 어깨와 골반은 보드와 나란히 둔다. (R1) |
| 7 | `SLIDING_TURN` | 슬라이딩 턴 | 완만한 곳에서 골반을 보드 가운데에 두고 시작한다. (R6) | 두 다리를 고르게 굽혀 한 발에만 체중이 실리지 않게 한다. (R6) | 턴이 깊어질수록 체중을 뒷발로 옮겨 보드가 산 위쪽으로 돌아오게 한다. (R6) |
| 8 | `CARVING_TURN` | 카빙 턴 | 토 턴은 골반을 앞으로 밀면서 무릎을 굽힌다. (R7) | 힐 턴은 골반을 바인딩 하이백 쪽으로 낮춘다. (R7) | 지나간 자리에 넓게 긁힌 자국 대신 가는 선이 남았는지 확인한다. (R7) |
| 9 | `SHORT_TURN` | 숏턴 | 머리와 어깨는 가만히 두고 다리로 방향을 바꾼다. (R8) | 가파른 곳에서는 앞다리를 굽혀 몸을 경사 각도에 맞춘다. (R8) | 턴과 턴 사이에 멈칫하지 말고 바로 다음 턴으로 들어간다. (출처 미확인) |
| 10 | `SWITCH_RIDING` | 스위치 라이딩 | 넓고 완만한 슬로프에서 연습한다. (R9) | 토 엣지로 산 위를 보고 선 자세에서 힐 턴부터 시작한다. (R9) | 무릎은 가볍게 굽히고 몸을 보드 한가운데에 둔다. (R9) |
| 11 | `MOGUL` | 모글 | 발목, 무릎, 골반을 굽히고 등은 곧게 편다. (R10) | 처음에는 토 엣지로 모글 사이를 가로질러 지나가는 것부터 한다. (R10) | 범프 위로 넘지 말고 범프 사이로 돌아가는 길을 고른다. (R10) |
| 12 | `POWDER` | 파우더 | 체중의 60~70%를 뒷발에 실어 노즈를 띄운다. (R11) | 가라앉지 않게 평소보다 조금 빠르게 탄다. (R11, R12) | 팔을 휘두르지 말고 다리로 턴을 시작한다. (R12) |

### 보드 라이딩 참고 자료

1. [R1] Burton, Learn to Snowboard: Quick and Easy Tips for Beginners. https://www.burton.com/discover/s/article/learn-to-snowboard
2. [R2] Snowboard Addiction, How To Traverse. https://snowboardaddiction.com/blogs/training-education/how-to-traverse
3. [R3] Snowboard Addiction, Almost Turning. https://snowboardaddiction.com/blogs/training-education/almost-turning
4. [R4] Snowboard Addiction, First Turns. https://snowboardaddiction.com/blogs/training-education/first-turns
5. [R5] The Manual, Snowboarding tips to change edges. https://themanual.com/outdoors/snowboarding-tips-to-change-edges
6. [R6] Snowboard Addiction, Round Smooth Turns. https://snowboardaddiction.com/blogs/training-education/round-smooth-turns
7. [R7] Ridestore Magazine, How to carve on a snowboard. https://www.ridestore.com/mag/how-to-carve-on-a-snowboard/
8. [R8] Dope Snow, Intermediate snowboarding tips. https://www.dopesnow.com/mag/intermediate-snowboarding-tips/
9. [R9] Burton, Snowboard Tricks to Learn (Ride Switch 항목). https://burton.com/discover/s/article/snowboard-tricks-to-learn
10. [R10] Snowboard Addiction, How To Ride Bumpy Terrain And Moguls On A Snowboard. https://snowboardaddiction.com/blogs/training-education/15216169-how-to-ride-bumpy-terrain-and-moguls-on-a-snowboard
11. [R11] Dope Snow, How to snowboard in powder. https://www.dopesnow.com/mag/how-to-snowboard-in-powder/
12. [R12] Burton, How to Snowboard in Powder. https://www.burton.com/blogs/the-burton-blog/how-to-snowboard-in-powder

## 보드 트릭 (BOARD TRICK)

| 순서 | code | 이름 | 팁 1 | 팁 2 | 팁 3 |
|---|---|---|---|---|---|
| 1 | `TAIL_PRESS` | 테일 프레스 | 체중을 뒷다리 위로 옮기고 상체는 세운다. (T1) | 체중이 뒷바인딩보다 뒤로 넘어가면 미끄러지니 바인딩 위에 둔다. (T1) | 앞다리 힘을 천천히 빼서 노즈를 들어 올린다. (T1) |
| 2 | `NOSE_PRESS` | 노즈 프레스 | 골반을 노즈 쪽 위로 옮겨 체중을 싣는다. (T2) | 평지나 완만한 곳에서 먼저 연습한다. (T2) | 빠져나올 때는 체중을 보드 가운데로 되돌린다. (T1) |
| 3 | `TRIPOD` | 트라이포드 | 평지에서 노즈 쪽으로 숙여 두 손을 어깨너비로 짚는다. (T1) | 눈에 닿은 보드 바닥은 평평하게 두고 엣지가 서지 않게 한다. (T1) | 손으로 눈을 밀어 상체를 세우고 체중을 다리로 되돌린다. (T1) |
| 4 | `OLLIE` | 알리 | 체중을 뒷발로 옮겨 테일을 눌러 힘을 모은다. (T1, T3) | 뜨면 무릎을 가슴 쪽으로 당긴다. (T1, T3) | 두 발로 동시에 착지하고 무릎을 굽혀 충격을 받는다. (T1) |
| 5 | `NOLLIE` | 놀리 | 무릎을 굽히고 체중을 노즈 쪽으로 옮긴다. (T3) | 보드를 튕겨 올리면서 무릎을 가슴 쪽으로 당긴다. (T3) | 착지는 뒷발로, 테일 프레스 자세로 내린다. (T3) |
| 6 | `SHIFTY` | 쉬프티 | 완만한 슬로프에서 곧게 내려가며 연습한다. (T6) | 뛸 때는 어깨를 테일 쪽에 둔 채로 뜨고, 공중에서 비튼다. (T6) | 상체와 하체를 서로 반대로 비틀고, 착지 전에 풀어 곧게 내린다. (T6) |
| 7 | `FRONTSIDE_180` | 프론트사이드 180 | 완만한 경사에서 힐 엣지로 미끄러지며 도는 것부터 연습한다. (T4) | 상체를 반대로 감았다가 팔과 어깨를 도는 쪽으로 휘두른다. (T4) | 뜰 때 다리를 쭉 펴서 높이 뜨면 덜 돌려도 된다. (T4) |
| 8 | `BACKSIDE_180` | 백사이드 180 | 넓고 완만하며 눈이 부드러운 곳에서 하고, 빙판과 붐비는 곳은 피한다. (T5) | 돌면서 산 위쪽, 보드 뒤쪽을 보며 착지 지점을 찾는다. (T5) | 착지할 때 무릎을 굽힌 채로 충격을 받는다. (T5) |
| 9 | `BUTTER_180` | 버터 180 | 평지에서 산 위를 보고 선 자세로 시작한다. (T2) | 도는 반대쪽으로 몸을 감았다가 상체가 먼저 돈다. (T2) | 도는 동안 가려는 쪽을 계속 본다. (T2) |
| 10 | `NOSE_ROLL_180` | 노즈롤 180 | 백사이드 180으로 스위치 착지하는 것을 먼저 익힌다. (T7) | 180 점프와 같은 만큼 돌되 보드를 띄우지 않고 노즈 위로 굴린다. (T7) | 도는 동안 노즈를 눈에 가볍게 붙인 채로 둔다. (T7) |

### 보드 트릭 참고 자료

1. [T1] Burton, Snowboard Tricks to Learn (Ollie, Press, Tripod 항목). https://burton.com/discover/s/article/snowboard-tricks-to-learn
2. [T2] Ridestore Magazine, How to butter on a snowboard. https://www.ridestore.com/mag/how-to-butter-on-a-snowboard/
3. [T3] Snowboard Addiction, Adding Ollies And Nollies. https://snowboardaddiction.com/blogs/training-education/adding-ollies-and-nollies
4. [T4] Snowboard Addiction, Your First Frontside 180s On A Snowboard. https://snowboardaddiction.com/blogs/training-education/your-first-frontside-180s-on-a-snowboard
5. [T5] Ridestore Magazine, How to do your first backside 180 on a snowboard. https://www.ridestore.com/mag/how-to-do-your-first-backside-180-on-a-snowboard/
6. [T6] Snowboard Addiction, How To Backside Shifty On A Snowboard. https://snowboardaddiction.com/blogs/training-education/how-to-backside-shifty-on-a-snowboard
7. [T7] Snowboard Addiction, How To 180 Nose Roll. https://snowboardaddiction.com/blogs/training-education/how-to-180-nose-roll

## 보드 파크 (BOARD PARK)

| 순서 | code | 이름 | 팁 1 | 팁 2 | 팁 3 |
|---|---|---|---|---|---|
| 1 | `BOX_50_50` | 박스 50-50 | 박스 3m쯤 앞에서 보드를 똑바로 두고 바닥을 평평하게 한다. (P1) | 박스 바로 앞에서 엣지를 세우거나 방향을 틀지 않는다. (P1) | 옆으로 빠지면 버티지 말고 그대로 미끄러지거나 뛰어내린다. (P1) |
| 2 | `STRAIGHT_AIR` | 킥커 스트레이트 에어 | 헬멧을 쓰고, 다른 사람이 뛰는 것을 먼저 보며 속도를 가늠한다. (P1, P2) | 립에 오르기 전에 보드를 평평하게 펴서 똑바로 향한다. (P1, P3) | 착지 지점을 보며 보드 바닥을 평평하게, 무릎을 굽혀 내린다. (P1, P3) |
| 3 | `INDY_GRAB` | 인디 그랩 | 너클을 넘길 만큼만, 적당한 속도로 킥커에 들어간다. (P3) | 먼저 높이 뜨고, 무릎을 끌어올려 보드를 몸 쪽으로 가져온 뒤 잡는다. (P4) | 뒷손으로 두 무릎 사이에 올라온 보드를 잡고, 발 사이를 내려다보지 않는다. (P3, P4) |
| 4 | `MUTE_GRAB` | 뮤트 그랩 | 앞손으로 두 발 사이의 토 엣지를 잡는다. (P4, P6) | 잡는 동안 어깨는 착지 쪽을 향해 반듯하게 둔다. (P6) | 킥커를 완전히 떠난 뒤에 손을 뻗어야 균형을 잃지 않는다. (P6) |
| 5 | `TAIL_GRAB` | 테일 그랩 | 뒷다리를 당겨 올리고 앞다리는 편다. (P7) | 상체를 숙여 손을 뻗지 말고, 시선은 뒤가 아니라 앞에 둔다. (P6, P7) | 처음에는 잠깐 건드리는 것부터 하고 오래 잡는 것은 나중에 한다. (P6) |
| 6 | `NOSE_GRAB` | 노즈 그랩 | 립은 평소 점프와 똑같이 떠나야 공중에서 균형이 맞는다. (P7) | 앞무릎을 당겨 올리고 뒷다리는 아래로 편다. (P7) | 상체는 그대로 두고 노즈를 앞손 쪽으로 끌어올려 잡는다. (P6, P7) |
| 7 | `MELON_GRAB` | 멜론 그랩 | 곧게 뜬 뒤 무릎을 접는다. (P6) | 앞손을 앞다리 뒤로 넣어 두 바인딩 사이의 힐 엣지를 잡는다. (P4, P6) | 너무 일찍 잡지 말고 먼저 높이 뜬 다음 잡는다. (P4) |
| 8 | `RAIL_50_50` | 레일 50-50 | 파크에 들어가기 전에 헬멧을 썼는지 확인한다. (P2) | 체중을 레일 바로 위에 두어 보드 바닥이 평평하게 미끄러지게 한다. (P5) | 두 발에 체중을 똑같이 나눠 균형을 잡는다. (P5) |
| 9 | `BACKSIDE_BOARDSLIDE` | 백사이드 보드슬라이드 | 박스 앞쪽 절반은 50-50으로 타고 뒤쪽 절반에서 보드를 옆으로 돌린다. (P9) | 상체와 팔은 진행 방향을 보고 하체만 돌린다. (P9) | 힐 엣지로 미끄러져 넘어지지 않게 체중을 낮게, 앞쪽에 둔다. (P9) |
| 10 | `FRONTSIDE_BOARDSLIDE` | 프론트사이드 보드슬라이드 | 50-50으로 들어가면서 상체와 팔을 테일 쪽으로 비틀어 둔다. (P10) | 뒤로 미끄러지면서도 시선은 진행 방향 앞에 둔다. (P10) | 속도가 너무 느리면 잘 미끄러지지 않으니 충분히 붙여 들어간다. (P10) |
| 11 | `STALEFISH_GRAB` | 스테일피시 그랩 | 뒷손으로 두 발 사이의 힐 엣지를 잡는다. (P4, P6) | 뒷무릎이 뒷손 아래를 지난 뒤에 다리를 끌어올린다. (P6) | 킥커를 완전히 떠난 뒤에 손을 뻗어야 착지가 흔들리지 않는다. (P6) |
| 12 | `KICKER_BACKSIDE_180` | 킥커 백사이드 180 | 스트레이트 에어가 편한 작은 킥커에서 시작한다. (P12) | 토 엣지를 세게 파고들지 말고, 보드를 평평하게 두고 토 엣지에 살짝 힘을 준다. (P11) | 공중에서는 몸을 가만히 두고 너클을 보며 토 엣지부터 내린다. (P11, P12) |
| 13 | `METHOD_GRAB` | 메소드 그랩 | 멜론 그랩을 먼저 익히고, 같은 자리인 바인딩 사이 힐 엣지를 앞손으로 잡는다. (P8) | 엄지를 보드 윗면에 걸어 단단히 잡는다. (P8) | 잡은 채로 백사이드 쉬프티를 더해 보드를 뒤로 비튼다. (P8) |
| 14 | `KICKER_FRONTSIDE_360` | 킥커 프론트사이드 360 | 눈 위에 오르기 전에 트램펄린에서 회전 타이밍을 먼저 익힌다. (P13) | 뜨기 전에 몸을 반대로 감고, 머리와 어깨부터 돌린다. (P13) | 고개를 들고 어깨 너머로 착지 지점을 찾고, 아래를 내려다보지 않는다. (P13) |

### 보드 파크 참고 자료

1. [P1] Burton, Snowboard Tricks to Learn (50-50, Straight Air 항목). https://burton.com/discover/s/article/snowboard-tricks-to-learn
2. [P2] Ridestore Magazine, How to jump on a snowboard. https://www.ridestore.com/mag/how-to-jump-on-a-snowboard/
3. [P3] Whitelines, How to do an Indy grab with Nate Kern. https://whitelines.com/snowboarding-advice/trick-tips/kicker/straight-air-trick-tips-nate-kern.html
4. [P4] Snowboard Addiction, Basic Grabs On A Snowboard. https://snowboardaddiction.com/blogs/training-education/basic-grabs-on-a-snowboard
5. [P5] Snowboard Addiction, Sliding On Your Board. https://snowboardaddiction.com/blogs/training-education/sliding-on-your-board
6. [P6] Ridestore Magazine, How to do snowboard grabs. https://www.ridestore.com/mag/how-to-do-snowboard-grabs
7. [P7] Snowboard Addiction, How To Nose & Tail Grab On A Snowboard. https://snowboardaddiction.com/blogs/training-education/how-to-nose-tail-grab-on-a-snowboard
8. [P8] Snowboard Addiction, How To Method. https://snowboardaddiction.com/blogs/training-education/how-to-method
9. [P9] Snowboard Addiction, How To Backside Boardslide On A Snowboard. https://snowboardaddiction.com/blogs/training-education/how-to-backside-boardslide-on-a-snowboard
10. [P10] Snowboard Addiction, How To Frontside Boardslide. https://snowboardaddiction.com/blogs/training-education/how-to-frontside-boardslide
11. [P11] Whitelines, Slo-mo trick tips: Backside 180. https://whitelines.com/trick-tips/kicker-trick-tips/slo-mo-trick-tips-backside-180.html
12. [P12] Snowboard Addiction, How To Backside 180 On Park Jumps. https://snowboardaddiction.com/blogs/training-education/how-to-backside-180-on-park-jumps
13. [P13] Snowboard Addiction, How To Frontside 360 (Tramp Board). https://snowboardaddiction.com/blogs/training-education/how-to-frontside-360

## 스키 라이딩 (SKI RIDING)

| 순서 | code | 이름 | 팁 1 | 팁 2 | 팁 3 |
|---|---|---|---|---|---|
| 1 | `SKI_WEDGE_STOP` | A자 제동 | 뒤꿈치를 바깥으로 밀어 스키 뒤쪽을 벌린다. (SR1) | 스키 앞끝은 조금 떨어뜨려 서로 겹치지 않게 한다. (SR1) | 무릎을 굽힌 운동 자세를 유지한다. (SR2) |
| 2 | `SKI_PLUG_BOGEN` | 플루그 보겐 | A자를 유지한 채 도는 쪽 반대편 바깥 스키에 체중을 더 싣는다. (SR1) | 상체와 팔은 움직이지 않고 가만히 둔다. (SR1) | 처음에는 폴 없이 두 손을 바깥 스키 쪽 무릎에 얹고 연습한다. (SR1) |
| 3 | `SKI_SIDESLIP` | 사이드 슬립 | 스키를 경사 가로로 두고 산 위쪽 엣지를 세운 채 선다. (SR3) | 다리를 펴서 스키를 평평하게 하면 옆으로 미끄러진다. (SR3) | 멈출 때는 무릎을 산 위쪽으로 굽혀 엣지를 다시 세운다. (SR3) |
| 4 | `SKI_STEM_TURN` | 슈템 턴 | 경사 가로로 선 자세에서 발목, 무릎, 허리를 살짝 굽힌다. (SR4) | 산 위쪽 스키의 뒤꿈치를 밀어 앞끝이 가려는 쪽을 향하게 한다. (SR4) | 새 바깥 스키로 체중을 옮기고 안쪽 스키를 끌어와 나란히 맞춘다. (SR4) |
| 5 | `SKI_PARALLEL_TURN` | 패러렐 턴 | 무릎을 살짝 굽히고 상체는 산 아래를 향한다. (SR5) | 턴을 시작할 때 바깥 다리에 체중을 싣는다. (SR5) | 안쪽 스키는 들어 올리지 말고 눈 위에서 끌어와 나란히 맞춘다. (SR5) |
| 6 | `SKI_HOCKEY_STOP` | 하키 스톱 | A자 제동과 턴으로 멈출 수 있게 된 뒤 연습한다. (SR6) | 무릎을 굽힌 채 산 아래로 내려가다가 골반과 어깨를 경사 가로로 돌린다. (SR2) | 멈추는 동안 체중은 산 아래쪽 스키에 싣는다. (SR6) |
| 7 | `SKI_CARVING_TURN` | 카빙 턴 | 골반과 어깨가 아니라 발목과 무릎을 기울여 엣지를 세운다. (SR7) | 상체와 골반은 흔들리지 않게 가만히 둔다. (SR7) | 지나간 자리에 긁힌 자국 대신 가는 선이 남았는지 확인한다. (SR7) |
| 8 | `SKI_SHORT_TURN` | 숏턴 | 상체는 산 아래를 향한 채 다리와 스키만 좌우로 돌린다. (SR8) | 폴은 산 아래쪽으로 곧게 뻗어 찍어 다음 턴을 시작한다. (SR8) | 한 턴의 끝이 다음 턴의 시작이 되게 일정한 리듬으로 잇는다. (SR8) |
| 9 | `SKI_MOGUL` | 모글 | 다리로 범프를 받아 내고 머리와 어깨 높이는 그대로 둔다. (SR9) | 시선은 적어도 범프 하나 앞에 두고 길을 미리 정한다. (SR9) | 턴이 끝날 때마다 폴을 앞쪽 산 아래로 뻗어 찍는다. (SR9) |
| 10 | `SKI_POWDER` | 파우더 | 두 스키에 체중을 고르게 나눠 싣는다. (SR10) | 두 스키가 거의 닿을 만큼 붙여서 탄다. (SR10) | 가라앉지 않게 스키 앞끝을 산 아래로 두고 속도를 유지한다. (SR10) |

### 스키 라이딩 참고 자료

1. [SR1] CheckYeti, The right skiing technique: getting started with the snow plough. https://www.checkyeti.com/blog/en/skiing-technique-snow-plough
2. [SR2] Stio, How to Stop on Skis. https://stio.com/blogs/ski-snowboard/how-to-stop-on-skis
3. [SR3] PSIA-NW, Alpine Level I Tasks: Side Slip. https://www.psia-nw.org/video-galleries/alpine-level-i-tasks/side-slip
4. [SR4] Outside Bozeman, The Stem Turn. https://outsidebozeman.com/activities/skiing/alpine-skiing/the-stem-turn
5. [SR5] Ridestore Magazine, Parallel turns skiing. https://www.ridestore.com/mag/parallel-turns-skiing/
6. [SR6] Advnture, How to stop on skis. https://www.advnture.com/how-to/stop-on-skis
7. [SR7] Carv, How To Carve on Skis. https://getcarv.com/blog/how-to-carve-on-skis
8. [SR8] Frommer's, Lito's Tech Tip: Short Turns, the Key to Black Slopes. https://www.frommers.com/trip-ideas/winter-sport/litos-tech-tip-short-turns-the-key-to-black-slopes/
9. [SR9] Carv, How To Ski Moguls. https://getcarv.com/blog/how-to-ski-moguls
10. [SR10] Dope Snow, How to ski in powder. https://www.dopesnow.com/mag/how-to-ski-in-powder/

## 스키 트릭 (SKI TRICK)

| 순서 | code | 이름 | 팁 1 | 팁 2 | 팁 3 |
|---|---|---|---|---|---|
| 1 | `SKI_SWITCH` | 스위치 스키 | 속도가 거의 붙지 않는 완만한 곳에서 시작한다. (ST1) | 볼 어깨를 하나 정하고 그 어깨 너머로 진행 방향을 본다. (ST1) | 무릎과 발목을 굽히고 턴 바깥 스키에 체중을 싣는다. (ST1) |
| 2 | `SKI_OLLIE` | 알리 | 스키를 모으고 서서 앞으로 기댔다가 골반을 테일 위로 옮긴다. (ST2) | 팔만 휘두르지 말고 무릎을 다 펴며 스키가 휜 힘으로 뜬다. (ST2) | 스키가 눈에서 떨어지면 골반을 앞으로 민다. (ST2) |
| 3 | `SKI_TAIL_BUTTER` | 테일 버터 | 평지나 아주 완만한 곳에서 연습한다. (출처 미확인) | 두 스키를 모은 채 체중을 테일 쪽으로 옮겨 앞끝을 띄운다. (출처 미확인) | 테일에 체중을 실은 채 두 스키를 함께 돌린다. (ST1) |
| 4 | `SKI_NOSE_BUTTER` | 노즈 버터 | 처음에는 제자리에서 앞으로 체중을 실어 테일을 띄워 본다. (출처 미확인) | 두 스키를 모은 채 앞끝에 체중을 싣는다. (출처 미확인) | 상체만 숙이지 말고 골반째 앞으로 옮긴다. (출처 미확인) |
| 5 | `SKI_GROUND_180` | 그라운드 180 | 살짝 웅크렸다가 몸을 들어 올리며 뜬다. (ST3) | 회전하는 힘은 주로 어깨에서 낸다. (ST3) | 스키를 나란히, 평평하게 두어 엣지가 걸리지 않게 한다. (ST3) |
| 6 | `SKI_SHIFTY` | 쉬프티 | 눈 밖에서 하체와 상체를 서로 반대로 비트는 동작부터 연습한다. (ST2) | 작은 롤러와 낮은 점프에서 시작한다. (ST2) | 착지 전에 비튼 몸을 풀어 스키와 상체가 함께 앞을 향하게 한다. (ST2) |

### 스키 트릭 참고 자료

1. [ST1] Ridestore Magazine, How to ski switch (backwards). https://www.ridestore.com/mag/how-to-ski-switch-backwards/
2. [ST2] Ridestore Magazine, Easy air tricks to learn on skis (Ollie, 180, Shifty 항목). https://www.ridestore.com/mag/easy-air-tricks-to-learn-on-skis/
3. [ST3] Neilson, Five skiing tricks to master (The 180 항목). https://www.neilson.co.uk/ski/articles/five-skiing-tricks-to-master

## 스키 파크 (SKI PARK)

| 순서 | code | 이름 | 팁 1 | 팁 2 | 팁 3 |
|---|---|---|---|---|---|
| 1 | `SKI_BOX_50_50` | 박스 50-50 | 낮고 넓어서 뛰지 않고 올라가는 박스부터 시작한다. (SP1) | 두 스키를 앞으로 향하게, 바닥은 평평하게 두고 미끄러진다. (SP1) | 시선은 발밑이 아니라 박스 끝에 둔다. (SP1) |
| 2 | `SKI_STRAIGHT_AIR` | 스트레이트 에어 | 헬멧을 쓰고 작은 롤러와 작은 점프부터 시작한다. (SP6) | 발끝이 킥커를 떠날 때 다리를 끝까지 편다. (SP2) | 살짝 앞으로 기울여 스키 전체가 동시에 닿게 착지한다. (SP2) |
| 3 | `SKI_SAFETY_GRAB` | 세이프티 그랩 | 파크 점프를 충분한 속도로 편하게 뛸 수 있을 때 그랩을 시작한다. (SP3) | 같은 쪽 손으로 부츠 근처 스키 바깥 엣지를 잡는다. (SP3, SP4) | 손을 아래로 뻗지 말고 무릎을 몸 쪽으로 끌어올린다. (SP3) |
| 4 | `SKI_MUTE_GRAB` | 뮤트 그랩 | 립에서 무릎을 끝까지 펴서 떠야 몸이 기울지 않는다. (SP3) | 반대쪽 손으로 반대편 스키의 바인딩 근처 바깥 엣지를 잡는다. (SP3, SP4) | 손을 내리지 말고 무릎을 올리며, 처음에는 잡는 것에만 집중한다. (SP3) |
| 5 | `SKI_TAIL_GRAB` | 테일 그랩 | 점프 전에 눈 위에 누워 잡는 동작을 먼저 연습한다. (SP3, SP4) | 두 발을 모으고 무릎을 굽힌 채 뒤로 손을 뻗어 테일 끝을 잡는다. (SP3) | 테일 끝에서 몇 cm 안쪽의 바깥 엣지를 잡아도 된다. (SP4) |
| 6 | `SKI_JAPAN_GRAB` | 재팬 그랩 | 리조트 파크나 트램펄린에서 충분히 익힌 뒤 큰 점프에 쓴다. (SP4) | 오른손을 오른 무릎 아래로 넣어 왼쪽 스키 부츠 아래 안쪽 엣지를 잡는다. (SP4) | 뛰기 전에 무릎을 굽히고 손으로 스키를 잡는 동작을 그려 본다. (SP4) |
| 7 | `SKI_BOX_SLIDE` | 박스 슬라이드 | 낮은 박스에서 시작한다. (SP5) | 박스에 오르며 90도 돌아 스키가 박스를 가로지르게 하고 상체는 앞을 본다. (SP5, SP6) | 박스를 떠날 때 몸을 반대로 돌려 스키를 경사와 나란히 해서 착지한다. (SP6) |
| 8 | `SKI_RAIL_50_50` | 레일 50-50 | 헬멧을 쓰고, 넓은 박스에 익숙해진 뒤 레일로 넘어간다. (SP1) | 스키 바닥을 평평하게 두어 엣지가 걸리지 않게 한다. (SP1) | 미끄러져 넘어질 때 손으로 짚지 말고 넘어지는 쪽으로 몸을 맡긴다. (SP1) |
| 9 | `SKI_KICKER_180` | 킥커 180 | 뜨기 전에 상체를 도는 반대쪽으로 살짝 감는다. (SP6) | 스키를 모아 평평하게 두어 엣지가 걸리지 않게 한다. (SP5, SP6) | 어깨 너머로 착지 지점을 보고 무릎을 부드럽게 굽혀 내린다. (SP6) |
| 10 | `SKI_KICKER_360` | 킥커 360 | 킥커 180이 확실해진 뒤에 시도한다. (SP5) | 도는 반대쪽으로 몸을 감았다가 풀면서 돈다. (SP5) | 회전을 풀자마자 착지 지점을 찾고 몸을 살짝 앞으로 숙여 내린다. (SP5) |

### 스키 파크 참고 자료

1. [SP1] Ridestore Magazine, How to hit boxes and rails on skis. https://www.ridestore.com/mag/how-to-hit-boxes-and-rails-on-skis/
2. [SP2] Ridestore Magazine, How to hit jumps on skis. https://www.ridestore.com/mag/how-to-hit-jumps-on-skis/
3. [SP3] US Sports Camps, Three basic freestyle grabs for skiing. https://www.ussportscamps.com/tips/three-basic-freestyle-grabs-for-skiing
4. [SP4] Backcountry Access, Backcountry Ski Tricks 101: Stylish Freestyle Grabs. https://backcountryaccess.com/blog/p/backcountry-ski-tricks-101-stylish-freestyle-grabs
5. [SP5] Neilson, Five skiing tricks to master (Basic Box Grind, 180, 360 항목). https://www.neilson.co.uk/ski/articles/five-skiing-tricks-to-master
6. [SP6] Ridestore Magazine, Easy air tricks to learn on skis (180, Shifty 항목과 안전 조언). https://www.ridestore.com/mag/easy-air-tricks-to-learn-on-skis/

## 검수할 점

- 출처 미확인 팁: 보드 숏턴 팁 3, 스키 테일 버터 팁 1과 팁 2, 스키 노즈 버터 팁 3개 전부. 스키 버터를 다룬 글은 영상이거나 열리지 않아(Ski Magazine 로그인, Newschoolers 403) 본문을 확인하지 못했다. 노즈 버터는 빼거나 사용자가 직접 확인한 팁으로 바꿔야 한다.
- 협회 자료: 스키 사이드 슬립만 PSIA-NW 공개 페이지로 확인했다. 나머지는 브랜드, 코칭 사이트, 잡지 글이다. AASI 자료와 REI 글(403), NC State 교재(403)는 열리지 않았다.
- 스키 이름: A자 제동, 플루그 보겐, 슈템 턴, 패러렐 턴, 하키 스톱은 국내 강습에서 쓰는 이름으로 골랐다. 플루그 턴은 플루그 보겐과 같은 동작이라 따로 넣지 않았다.- 하키 스톱 팁 2의 "골반과 어깨를 경사 가로로 돌린다"(Stio)와 Advnture의 "상체가 아니라 발로 돈다"는 서로 결이 다르다. 상체만 먼저 돌리지 말라는 뜻으로 보고 Stio 쪽을 넣었다.
- 스키 쉬프티는 그라운드 트릭이라기보다 작은 롤러에서 하는 기술이다. 스키 트릭 갈래가 작아서 여기에 두었고, 스키 파크로 옮겨도 된다. 보드 쉬프티도 같은 이유로 트릭에 두었다.
- 박스 슬라이드(스키)는 Neilson의 Basic Box Grind다. 국내에서 부르는 이름(사이드 슬라이드, 박스 90 등)이 따로 있으면 이름만 바꾼다.
- 크로스 그랩은 따로 넣지 않았다. 열어 본 자료에서 뮤트 그랩이 스키를 X자로 교차한 상태로 잡는 것으로 설명돼 있어 뮤트에 포함된다고 봤다.
- 원풋, 놀리 180, 버터 360은 넣지 않았다. 원풋은 뜻이 여럿(한 발 빼고 타기, 한 발 떼는 트릭)이고, 놀리 180과 버터 360은 단계별 설명이 있는 페이지를 찾지 못했다.
- 킥커 프론트사이드 360(P13)은 트램펄린 연습 글이다. 몸 쓰는 법은 같지만 눈 위 킥커 진입과 안전 조언은 없어서, 팁 1을 "트램펄린에서 먼저 익힌다"로 두었다.
- 킥커 180은 보드에서 백사이드 180으로 정했다. 프론트사이드 180 킥커가 더 쉽다고 보는 강습도 있으니 하나 더 넣을지 정한다.
- 보드 파크 순서: 그랩 5개(인디, 뮤트, 테일, 노즈, 멜론)를 레일보다 앞에 두었고, 스테일피시와 메소드는 회전 기술 사이에 두었다.
- 숫자: 박스 50-50의 "3m쯤"은 원문 "about ten feet"를 옮긴 것이다. 파우더(보드)의 "60~70%"는 원문 수치 그대로다.
- R9, T1, P1은 같은 Burton 글이고, ST2와 SP6도 같은 Ridestore 글이다. 갈래별 목록을 따로 두려고 번호를 나눴다.
- 보드 노즈 프레스 팁 3은 Burton 글의 프레스(테일 프레스) 설명에서 빠져나오는 동작을 가져온 것이다.
- 펜듈럼, 슬라이딩 턴, 프로그레시브 S턴의 이름과 팁 매칭은 이전 초안의 검수 사항 그대로 남아 있다(국내 강습 용어와 영어 자료가 딱 맞지 않음).

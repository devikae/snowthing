# 연습 스티커북 기술과 팁 초안 (IKA-124, 2026-11-30)

연습 스티커북(`/practice`)에 넣을 보드 기술 목록과 기술마다 보여줄 팁 3줄 초안이다. 사용자가 검수하고 고친 뒤, 확정한 목록을 마이그레이션의 초기 데이터(`practice_skill` INSERT)로 넣는다. 갈래는 라이딩(`RIDING`)과 트릭(`TRICK`) 두 개이고, 갈래 안에서는 쉬운 기술부터 어려운 기술 순서로 놓았다. `code`는 한 번 넣으면 바꾸지 않는다. 팁 끝의 괄호는 아래 참고 자료 번호다.

## 라이딩 (RIDING)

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

### 라이딩 참고 자료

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

## 트릭 (TRICK)

| 순서 | code | 이름 | 팁 1 | 팁 2 | 팁 3 |
|---|---|---|---|---|---|
| 1 | `TAIL_PRESS` | 테일 프레스 | 체중을 뒷다리 위로 옮기고 상체는 세운다. (T1) | 체중이 뒷바인딩보다 뒤로 넘어가면 미끄러지니 바인딩 위에 둔다. (T1) | 앞다리 힘을 천천히 빼서 노즈를 들어 올린다. (T1) |
| 2 | `NOSE_PRESS` | 노즈 프레스 | 골반을 노즈 쪽 위로 옮겨 체중을 싣는다. (T2) | 평지나 완만한 곳에서 먼저 연습한다. (T2) | 빠져나올 때는 체중을 보드 가운데로 되돌린다. (T1) |
| 3 | `TRIPOD` | 트라이포드 | 평지에서 노즈 쪽으로 숙여 두 손을 어깨너비로 짚는다. (T1) | 눈에 닿은 보드 바닥은 평평하게 두고 엣지가 서지 않게 한다. (T1) | 손으로 눈을 밀어 상체를 세우고 체중을 다리로 되돌린다. (T1) |
| 4 | `OLLIE` | 알리 | 체중을 뒷발로 옮겨 테일을 눌러 힘을 모은다. (T1, T3) | 뜨면 무릎을 가슴 쪽으로 당긴다. (T1, T3) | 두 발로 동시에 착지하고 무릎을 굽혀 충격을 받는다. (T1) |
| 5 | `NOLLIE` | 놀리 | 무릎을 굽히고 체중을 노즈 쪽으로 옮긴다. (T3) | 보드를 튕겨 올리면서 무릎을 가슴 쪽으로 당긴다. (T3) | 착지는 뒷발로, 테일 프레스 자세로 내린다. (T3) |
| 6 | `FRONTSIDE_180` | 프론트사이드 180 | 완만한 경사에서 힐 엣지로 미끄러지며 도는 것부터 연습한다. (T4) | 상체를 반대로 감았다가 팔과 어깨를 도는 쪽으로 휘두른다. (T4) | 뜰 때 다리를 쭉 펴서 높이 뜨면 덜 돌려도 된다. (T4) |
| 7 | `BACKSIDE_180` | 백사이드 180 | 넓고 완만하며 눈이 부드러운 곳에서 하고, 빙판과 붐비는 곳은 피한다. (T5) | 돌면서 산 위쪽, 보드 뒤쪽을 보며 착지 지점을 찾는다. (T5) | 착지할 때 무릎을 굽힌 채로 충격을 받는다. (T5) |
| 8 | `BUTTER_180` | 버터 180 | 평지에서 산 위를 보고 선 자세로 시작한다. (T2) | 도는 반대쪽으로 몸을 감았다가 상체가 먼저 돈다. (T2) | 도는 동안 가려는 쪽을 계속 본다. (T2) |
| 9 | `BOX_50_50` | 박스 50-50 | 박스 3m쯤 앞에서 보드를 똑바로 두고 바닥을 평평하게 한다. (T1) | 박스 바로 앞에서 엣지를 세우거나 방향을 틀지 않는다. (T1) | 옆으로 빠지면 버티지 말고 그대로 미끄러지거나 뛰어내린다. (T1) |
| 10 | `STRAIGHT_AIR` | 킥커 스트레이트 에어 | 헬멧을 쓰고, 다른 사람이 뛰는 것을 먼저 보며 속도를 가늠한다. (T1, T6) | 립에 오르기 전에 보드를 평평하게 펴서 똑바로 향한다. (T1, T7) | 착지 지점을 보며 보드 바닥을 평평하게, 무릎을 굽혀 내린다. (T1, T7) |
| 11 | `RAIL_50_50` | 레일 50-50 | 파크에 들어가기 전에 헬멧을 썼는지 확인한다. (T6) | 체중을 레일 바로 위에 두어 보드 바닥이 평평하게 미끄러지게 한다. (T9) | 두 발에 체중을 똑같이 나눠 균형을 잡는다. (T9) |
| 12 | `INDY_GRAB` | 인디 그랩 | 너클을 넘길 만큼만, 적당한 속도로 킥커에 들어간다. (T7) | 먼저 높이 뜨고, 무릎을 끌어올려 보드를 몸 쪽으로 가져온 뒤 잡는다. (T8) | 뒷손으로 두 무릎 사이에 올라온 보드를 잡고, 발 사이를 내려다보지 않는다. (T7, T8) |

### 트릭 참고 자료

1. [T1] Burton, Snowboard Tricks to Learn (Ollie, Press, 50-50, Tripod, Straight Air 항목). https://burton.com/discover/s/article/snowboard-tricks-to-learn
2. [T2] Ridestore Magazine, How to butter on a snowboard. https://www.ridestore.com/mag/how-to-butter-on-a-snowboard/
3. [T3] Snowboard Addiction, Adding Ollies And Nollies. https://snowboardaddiction.com/blogs/training-education/adding-ollies-and-nollies
4. [T4] Snowboard Addiction, Your First Frontside 180s On A Snowboard. https://snowboardaddiction.com/blogs/training-education/your-first-frontside-180s-on-a-snowboard
5. [T5] Ridestore Magazine, How to do your first backside 180 on a snowboard. https://www.ridestore.com/mag/how-to-do-your-first-backside-180-on-a-snowboard/
6. [T6] Ridestore Magazine, How to jump on a snowboard. https://www.ridestore.com/mag/how-to-jump-on-a-snowboard/
7. [T7] Whitelines, How to do an Indy grab with Nate Kern. https://whitelines.com/snowboarding-advice/trick-tips/kicker/straight-air-trick-tips-nate-kern.html
8. [T8] Snowboard Addiction, Basic Grabs On A Snowboard. https://snowboardaddiction.com/blogs/training-education/basic-grabs-on-a-snowboard
9. [T9] Snowboard Addiction, Sliding On Your Board. https://snowboardaddiction.com/blogs/training-education/sliding-on-your-board

## 검수할 점

- 출처 미확인: 숏턴 팁 3("턴 사이에 멈칫하지 말 것")은 스키 자료(Frommer's)에서만 확인했다. 보드 자료로 바꾸거나 다른 팁으로 바꿔야 한다.
- 협회 자료가 없다: AASI/PSIA, CASI, BASI, KSIA 페이지는 열리지 않거나(REI의 PSIA-AASI 연계 글은 403) 본문을 확인하지 못해 쓰지 않았다. 전부 브랜드, 코칭 사이트, 잡지 글이다.
- 펜듈럼: 국내에서 낙엽과 비기너 턴 사이 단계로 부르는 이름으로 넣었다. 영어 자료에 같은 이름이 없어서 비슷한 연습(Almost Turning, 한 엣지로 사선 이동)으로 팁을 달았다. 리조트 강습에서 쓰는 뜻과 맞는지 확인이 필요하다.
- 슬라이딩 턴과 프로그레시브 S턴: 국내에서 쓰는 구분(뒤꿈치를 미는 슬라이딩, 점점 깊어지는 S턴)과 딱 맞는 영어 자료가 없다. 프로그레시브 S턴은 "턴 이어 타기", 슬라이딩 턴은 "둥근 턴 만들기" 자료로 팁을 달았다.
- 사이드 슬립 두 개: 낙엽 앞에 힐사이드, 토사이드 슬립을 따로 넣었다. 하나로 합치면 라이딩이 11개가 된다.
- 원풋, 레일 보드슬라이드, 킥커 180은 넣지 않았다. 원풋은 뜻이 여럿(한 발 라이딩, 한 발 떼는 그라운드 트릭)이라 정하지 못했고, 보드슬라이드는 연 페이지에 구체적인 동작 설명이 없었다.
- 순서: 트라이포드를 알리보다 앞에 두었고, 버터 180을 그라운드 180 두 개 뒤에 두었다. 인디 그랩은 킥커와 레일 뒤 마지막에 두었다.
- 숫자: 박스 50-50의 "3m쯤"은 원문 "about ten feet"를 옮긴 것이다. 파우더의 "60~70%"는 원문 수치 그대로다.
- R9와 T1은 같은 Burton 글이다. 갈래별 목록을 따로 두려고 번호를 나눴다.
- 노즈 프레스 팁 3은 Burton 글의 프레스(테일 프레스) 설명에서 빠져나오는 동작을 가져온 것이다.

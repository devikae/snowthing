// IKA-134 액세스 토큰 서명 키(ES256, P-256)를 만든다. 파일로 저장하지 않고 화면에만 출력한다.
//
// 실행: node scripts/generate-token-signing-key.cjs [kid]
//   kid를 주지 않으면 오늘 날짜로 만든다(예: snowthing-20261209).
//
// 출력
//   SNOWTHING_TOKEN_SIGNING_JWK      개인키 JWK. 비밀값이다. Parameter Store(SecureString) 또는 /etc/snowthing/prod.env에만 넣는다.
//                                    저장소, 티켓, PR, 채팅에 붙이지 않는다.
//   공개키 JWK                       비밀값이 아니다. 키를 바꿀 때 옛 공개키를 SNOWTHING_TOKEN_VERIFICATION_JWKS({"keys":[...]})에 남기면
//                                    교체 전에 발급한 토큰(최대 15분)이 계속 검증된다. 포인트 서비스가 직접 검증할 때(T6)도 이 공개키를 준다.
//
// 키 교체 순서: 새 키 생성 → 옛 공개키를 VERIFICATION_JWKS에 넣고 새 개인키를 SIGNING_JWK로 바꿔 배포
//              → 15분(액세스 토큰 수명) 뒤 VERIFICATION_JWKS에서 옛 키를 뺀다.
const crypto = require('node:crypto');

const kid = process.argv[2] || `snowthing-${new Date().toISOString().slice(0, 10).replace(/-/g, '')}`;
if (!/^[A-Za-z0-9._-]{1,64}$/.test(kid)) {
  console.error('kid는 영문, 숫자, 점, 밑줄, 하이픈으로 64자 이하만 쓴다.');
  process.exit(1);
}

const { privateKey, publicKey } = crypto.generateKeyPairSync('ec', { namedCurve: 'P-256' });
const privateJwk = { ...privateKey.export({ format: 'jwk' }), kid, alg: 'ES256', use: 'sig' };
const publicJwk = { ...publicKey.export({ format: 'jwk' }), kid, alg: 'ES256', use: 'sig' };

console.log('# 비밀값: 아래 한 줄을 Parameter Store 또는 prod.env에 넣는다');
console.log(`SNOWTHING_TOKEN_SIGNING_JWK=${JSON.stringify(privateJwk)}`);
console.log('');
console.log('# 공개키(비밀 아님): 키 교체 때 SNOWTHING_TOKEN_VERIFICATION_JWKS={"keys":[...]}에 넣는다');
console.log(JSON.stringify(publicJwk));

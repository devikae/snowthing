package com.ikae.snowthing.point.lookup;

/** 다른 패키지 테스트에서 랭킹 토큰과 잔액 토큰을 만들 때 쓴다(IKA-232). TestTokens는 패키지 안에서만 보인다. */
public final class RankingTokens {

    public static final String SECRET = TestTokens.SECRET;

    private RankingTokens() {}

    public static String rankings(long issuedAt) {
        return TestTokens.validRankings(issuedAt);
    }

    public static String points(String memberId, long issuedAt) {
        return TestTokens.valid(memberId, issuedAt);
    }
}

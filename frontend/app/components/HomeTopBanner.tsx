"use client";

import { useEffect, useState } from "react";
import { bannerOpenings, weatherPlacement, type SeasonOpenings } from "../lib/seasonOpening";
import { useKstToday } from "../lib/useKstToday";
import { fetchSeasonOpenings } from "../lib/useSeasonOpenings";
import { MainWeeklyWeather } from "./MainWeeklyWeather";
import { OpeningDdayBanner } from "./OpeningDdayBanner";

/** 개장일 응답을 기다리는 최대 시간. 넘으면 개장일 없음(기본 설정)으로 본다. */
const OPENINGS_WAIT_MS = 3000;

/**
 * 메인 자리 판단에 쓰는 개장일. 받기 전은 undefined, 받지 못했거나 3초 안에 오지 않으면 null이다.
 * 개장일 API가 응답 없이 매달리면(DB 장애로 연결을 기다리는 경우 등) 로딩 자리만 남으므로 시간이 지나면 정한다.
 * 이미 정한 값은 늦게 온 응답으로 바꾸지 않는다. 보던 날씨가 D-DAY로 갑자기 바뀌지 않게 한다.
 * 요청은 fetchSeasonOpenings가 한 번으로 묶으므로 상단과 하단이 같이 써도 한 번만 나간다.
 */
function useSettledOpenings(): SeasonOpenings | null | undefined {
  const [openings, setOpenings] = useState<SeasonOpenings | null | undefined>(undefined);

  useEffect(() => {
    let alive = true;
    const timer = window.setTimeout(() => {
      if (alive) setOpenings((current) => (current === undefined ? null : current));
    }, OPENINGS_WAIT_MS);
    void fetchSeasonOpenings().then((data) => {
      if (alive) setOpenings((current) => (current === undefined ? data : current));
    });
    return () => {
      alive = false;
      window.clearTimeout(timer);
    };
  }, []);

  return openings;
}

/**
 * 메인 상단 한 자리. 관리자가 개장 D-DAY 배너를 켰고 보일 리조트가 있으면 D-DAY를 보여 준다.
 * 아니면 관리자가 고른 날씨 자리(IKA-144)가 상단일 때만 주간 날씨를, 하단이나 숨김이면 비운다.
 * 개장일을 받지 못하거나 3초 안에 오지 않으면 기본값인 상단으로 보고 날씨를 보여 준다.
 * 정해지기 전에는 날씨 카드 높이만 잡아 두어 아래 게시판이 밀리지 않게 한다.
 */
export function HomeTopBanner() {
  const today = useKstToday();
  const openings = useSettledOpenings();

  if (!today || openings === undefined) {
    return <section className="weekly-weather is-loading" aria-hidden="true" />;
  }
  if (openings && bannerOpenings(openings, today).length > 0) {
    return <OpeningDdayBanner />;
  }
  return weatherPlacement(openings) === "TOP" ? <MainWeeklyWeather compact /> : null;
}

/**
 * 메인 아래쪽 자리(중간: 게시판 아래 오늘의 설질 위, 하단: 메인 맨 끝). 관리자가 고른 자리와 같을 때만 주간 날씨를 보여 준다.
 * 정해지기 전에는 아무것도 그리지 않는다. 개장일을 받지 못하면 기본값(상단)이라 여기에는 나오지 않는다.
 */
export function HomeSlotWeather({ placement }: { placement: "MIDDLE" | "BOTTOM" }) {
  const openings = useSettledOpenings();
  if (openings === undefined || weatherPlacement(openings) !== placement) return null;
  return (
    <div className={`home-weather-slot is-${placement.toLowerCase()}`}>
      <MainWeeklyWeather compact />
    </div>
  );
}

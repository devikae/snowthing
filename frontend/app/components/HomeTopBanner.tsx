"use client";

import { useEffect, useState } from "react";
import { bannerOpenings, type SeasonOpenings } from "../lib/seasonOpening";
import { useKstToday } from "../lib/useKstToday";
import { fetchSeasonOpenings } from "../lib/useSeasonOpenings";
import { MainWeeklyWeather } from "./MainWeeklyWeather";
import { OpeningDdayBanner } from "./OpeningDdayBanner";

/** 개장일 응답을 기다리는 최대 시간. 넘으면 날씨를 보여 준다. */
const OPENINGS_WAIT_MS = 3000;

/**
 * 메인 상단 한 자리. 관리자가 개장 D-DAY 배너를 켰고 보일 리조트가 있으면 D-DAY를, 아니면 주간 날씨를 보여 준다.
 * 개장일을 받지 못하거나 3초 안에 오지 않으면 날씨로 넘어간다. 정해지기 전에는 날씨 카드 높이만 잡아 두어 아래 게시판이 밀리지 않게 한다.
 */
export function HomeTopBanner() {
  const today = useKstToday();
  const [openings, setOpenings] = useState<SeasonOpenings | null | undefined>(undefined);

  useEffect(() => {
    let alive = true;
    // 개장일 API가 응답 없이 매달리면(DB 장애로 연결을 기다리는 경우 등) 로딩 자리만 남는다. 정해진 시간이 지나면 날씨로 넘어간다.
    // 이미 정한 화면은 늦게 온 응답으로 바꾸지 않는다. 보던 날씨가 D-DAY로 갑자기 바뀌지 않게 한다.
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

  if (!today || openings === undefined) {
    return <section className="weekly-weather is-loading" aria-hidden="true" />;
  }
  if (openings && bannerOpenings(openings, today).length > 0) {
    return <OpeningDdayBanner />;
  }
  return <MainWeeklyWeather />;
}

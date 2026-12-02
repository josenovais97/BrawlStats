-- Friend challenges in the Bubble app (2026-12-02, lib/bubble-challenge):
-- first to N Ranked wins within a day. Tags and names are public game data.
CREATE TABLE IF NOT EXISTS "bubble_challenges" (
    "id" TEXT NOT NULL,
    "from_tag" TEXT NOT NULL,
    "to_tag" TEXT NOT NULL,
    "from_name" TEXT NOT NULL,
    "to_name" TEXT NOT NULL,
    "target" INTEGER NOT NULL,
    "starts_at" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "ends_at" TIMESTAMP(3) NOT NULL,
    "declined" BOOLEAN NOT NULL DEFAULT false,

    CONSTRAINT "bubble_challenges_pkey" PRIMARY KEY ("id")
);
CREATE INDEX IF NOT EXISTS "bubble_challenges_from_tag_idx" ON "bubble_challenges"("from_tag");
CREATE INDEX IF NOT EXISTS "bubble_challenges_to_tag_idx" ON "bubble_challenges"("to_tag");
CREATE INDEX IF NOT EXISTS "bubble_challenges_ends_at_idx" ON "bubble_challenges"("ends_at");

-- Daily challenge (Brawldle) results from the Bubble app (2026-12-02,
-- lib/bubble-daily), so friends see each other's in the squad feed.
CREATE TABLE IF NOT EXISTS "bubble_daily" (
    "tag" TEXT NOT NULL,
    "day" DATE NOT NULL,
    "mode" TEXT NOT NULL,
    "solved" BOOLEAN NOT NULL,
    "guesses" INTEGER NOT NULL,

    CONSTRAINT "bubble_daily_pkey" PRIMARY KEY ("tag", "day", "mode")
);
CREATE INDEX IF NOT EXISTS "bubble_daily_day_idx" ON "bubble_daily"("day");

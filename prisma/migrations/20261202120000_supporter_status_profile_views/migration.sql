-- Bubble Supporter status (2026-12-02): one of a fixed list of lines
-- ("Looking for a duo"), picked in the app and shown on the profile.
ALTER TABLE "bubble_supporters" ADD COLUMN IF NOT EXISTS "status" TEXT;

-- Profile views per tag and day (2026-12-02), for the app's "views this
-- week". Counts only: nothing about who looked is stored.
CREATE TABLE IF NOT EXISTS "profile_views" (
    "tag" TEXT NOT NULL,
    "day" DATE NOT NULL,
    "views" INTEGER NOT NULL DEFAULT 0,

    CONSTRAINT "profile_views_pkey" PRIMARY KEY ("tag", "day")
);
CREATE INDEX IF NOT EXISTS "profile_views_day_idx" ON "profile_views"("day");

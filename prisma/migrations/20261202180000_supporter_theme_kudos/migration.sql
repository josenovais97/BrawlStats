-- Bubble Supporter profile theme (2026-12-02): gold, diamond, ruby, emerald
-- or galaxy (lib/supporter-theme); null is gold.
ALTER TABLE "bubble_supporters" ADD COLUMN IF NOT EXISTS "theme" TEXT;

-- Kudos visitors give a Supporter's profile (2026-12-02), per tag, day and
-- kind (lib/profile-kudos). Counts only; nothing about who gave them.
CREATE TABLE IF NOT EXISTS "profile_kudos" (
    "tag" TEXT NOT NULL,
    "day" DATE NOT NULL,
    "kind" TEXT NOT NULL,
    "count" INTEGER NOT NULL DEFAULT 0,

    CONSTRAINT "profile_kudos_pkey" PRIMARY KEY ("tag", "day", "kind")
);
CREATE INDEX IF NOT EXISTS "profile_kudos_day_idx" ON "profile_kudos"("day");

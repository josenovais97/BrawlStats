-- Bubble Supporter extras (2026-12-02): the brawler picked for the profile
-- cover (null: the trophy main), and the short profile link,
-- brawlzone.net/u/<slug>, made from the in-game name.
ALTER TABLE "bubble_supporters" ADD COLUMN IF NOT EXISTS "cover" INTEGER;
ALTER TABLE "bubble_supporters" ADD COLUMN IF NOT EXISTS "slug" TEXT;
CREATE UNIQUE INDEX IF NOT EXISTS "bubble_supporters_slug_key" ON "bubble_supporters"("slug");

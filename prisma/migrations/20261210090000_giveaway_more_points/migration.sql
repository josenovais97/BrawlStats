-- More ways to get giveaway points (2026-12-10): +1 each for the Telegram and
-- WhatsApp channels, on the entrant's word like the other follows, and +1 for
-- every day with a finished daily challenge puzzle.
ALTER TABLE "giveaway_entries" ADD COLUMN "followed_telegram" BOOLEAN NOT NULL DEFAULT false;
ALTER TABLE "giveaway_entries" ADD COLUMN "followed_whatsapp" BOOLEAN NOT NULL DEFAULT false;
ALTER TABLE "giveaway_entries" ADD COLUMN "daily_days" INTEGER NOT NULL DEFAULT 0;
ALTER TABLE "giveaway_entries" ADD COLUMN "last_daily" DATE;

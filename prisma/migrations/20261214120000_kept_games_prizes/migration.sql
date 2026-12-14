-- Every game kept for Bubble Supporters, and giveaway skins won by Supporters
-- who were in the draw automatically (2026-12-14).
CREATE TABLE "kept_players" (
    "tag" TEXT NOT NULL,
    "token_hash" TEXT NOT NULL,
    "name" TEXT,
    "created_at" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "seen_at" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "read_at" TIMESTAMP(3),

    CONSTRAINT "kept_players_pkey" PRIMARY KEY ("tag")
);

CREATE TABLE "kept_battles" (
    "tag" TEXT NOT NULL,
    "t" TEXT NOT NULL,
    "at" TIMESTAMP(3) NOT NULL,
    "game" JSONB NOT NULL,

    CONSTRAINT "kept_battles_pkey" PRIMARY KEY ("tag","t")
);

CREATE INDEX "kept_battles_tag_at_idx" ON "kept_battles"("tag", "at" DESC);

CREATE TABLE "giveaway_prizes" (
    "id" SERIAL NOT NULL,
    "giveaway" TEXT NOT NULL,
    "draw" INTEGER NOT NULL,
    "tag" TEXT NOT NULL,
    "prize" TEXT NOT NULL,
    "url" TEXT NOT NULL,
    "token_hash" TEXT NOT NULL,
    "until" TIMESTAMP(3) NOT NULL,
    "created_at" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "seen_at" TIMESTAMP(3),

    CONSTRAINT "giveaway_prizes_pkey" PRIMARY KEY ("id")
);

CREATE UNIQUE INDEX "giveaway_prizes_giveaway_draw_tag_key" ON "giveaway_prizes"("giveaway", "draw", "tag");
CREATE INDEX "giveaway_prizes_tag_idx" ON "giveaway_prizes"("tag");

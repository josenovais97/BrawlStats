-- Weekly Outdraft in the Bubble app (2.2): a week's five maps, and each player's first draft on them.
CREATE TABLE "bubble_weekly_boards" (
    "week" DATE NOT NULL,
    "data" JSONB NOT NULL,
    "created_at" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT "bubble_weekly_boards_pkey" PRIMARY KEY ("week")
);

CREATE TABLE "bubble_weekly" (
    "tag" TEXT NOT NULL,
    "week" DATE NOT NULL,
    "map" INTEGER NOT NULL,
    "points" INTEGER NOT NULL,
    "picks" INTEGER[],
    "created_at" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT "bubble_weekly_pkey" PRIMARY KEY ("tag", "week", "map")
);

CREATE INDEX "bubble_weekly_week_idx" ON "bubble_weekly"("week");

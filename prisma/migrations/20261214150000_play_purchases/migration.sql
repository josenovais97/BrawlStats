-- What Google Play says about each Supporter purchase, by the token's SHA-256.
CREATE TABLE "play_purchases" (
    "token_hash" TEXT NOT NULL,
    "state" TEXT NOT NULL,
    "checked_at" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT "play_purchases_pkey" PRIMARY KEY ("token_hash")
);

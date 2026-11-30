-- Bubble Supporter (app 1.47): the players whose friends may see their
-- Supporter badge. token_hash is a SHA-256 of the Play purchase token.
CREATE TABLE IF NOT EXISTS "bubble_supporters" (
    "tag" TEXT NOT NULL,
    "token_hash" TEXT NOT NULL,
    "created_at" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "updated_at" TIMESTAMP(3) NOT NULL,

    CONSTRAINT "bubble_supporters_pkey" PRIMARY KEY ("tag")
);

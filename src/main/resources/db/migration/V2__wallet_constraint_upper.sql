ALTER TABLE wallet
ADD CONSTRAINT chk_wallet_balance_in_cents_max
CHECK (balance_in_cents <= 1000000000);
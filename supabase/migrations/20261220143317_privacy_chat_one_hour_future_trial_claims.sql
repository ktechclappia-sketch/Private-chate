-- Keep existing trial claims and subscriptions untouched; only future claims change.
DO $migration$
DECLARE original text;
BEGIN
  SELECT pg_get_functiondef('public.privacy_claim_trial()'::regprocedure) INTO original;
  IF position('interval ''24 hours''' in original) = 0 THEN
    RAISE EXCEPTION 'Unexpected current privacy_claim_trial definition; review before migration';
  END IF;
  EXECUTE replace(original, 'interval ''24 hours''', 'interval ''1 hour''');
END;
$migration$;

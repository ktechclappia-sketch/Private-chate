function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status, headers: { "Content-Type": "application/json", "Cache-Control": "no-store" },
  });
}
function serviceKey() {
  const direct = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") || Deno.env.get("SUPABASE_SECRET_KEY");
  if (direct) return direct;
  try {
    const keys = JSON.parse(Deno.env.get("SUPABASE_SECRET_KEYS") || "{}");
    return keys.default || "";
  } catch { return ""; }
}
function fromHex(value: string): Uint8Array | null {
  if (!/^[0-9a-f]{64}$/i.test(value)) return null;
  const result = new Uint8Array(32);
  for (let i = 0; i < 32; i++) result[i] = parseInt(value.slice(i * 2, i * 2 + 2), 16);
  return result;
}
async function validSignature(raw: Uint8Array, signatureHex: string, secret: string) {
  const mode = Deno.env.get("RAZORPAY_MODE") || "live";
  if (!["live", "test"].includes(mode) || !keyId.startsWith(`rzp_${mode}_`)) {
    return json({ error: "payment_gateway_mode_mismatch" }, 503);
  }
  const signature = fromHex(signatureHex);
  if (!signature) return false;
  const key = await crypto.subtle.importKey(
    "raw", new TextEncoder().encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["verify"],
  );
  return await crypto.subtle.verify("HMAC", key, signature, raw);
}
async function rpc(base: string, key: string, args: Record<string, unknown>) {
  const response = await fetch(`${base}/rest/v1/rpc/privacy_capture_gateway_order`, {
    method: "POST",
    headers: { apikey: key, Authorization: `Bearer ${key}`, "Content-Type": "application/json" },
    body: JSON.stringify(args),
  });
  const text = await response.text();
  if (!response.ok) throw new Error(`activation_rpc_${response.status}:${text.slice(0, 240)}`);
  return text ? JSON.parse(text) : null;
}
Deno.serve(async (req) => {
  if (req.method !== "POST") return json({ error: "method_not_allowed" }, 405);
  const webhookSecret = Deno.env.get("RAZORPAY_WEBHOOK_SECRET") || "";
  const keyId = Deno.env.get("RAZORPAY_KEY_ID") || "";
  const keySecret = Deno.env.get("RAZORPAY_KEY_SECRET") || "";
  const base = Deno.env.get("SUPABASE_URL") || "";
  const dbKey = serviceKey();
  if (!webhookSecret || !keyId || !keySecret || !base || !dbKey) {
    return json({ error: "webhook_not_configured" }, 503);
  }

  const mode = Deno.env.get("RAZORPAY_MODE") || "live";
  if (!["live", "test"].includes(mode) || !keyId.startsWith(`rzp_${mode}_`)) {
    return json({ error: "payment_gateway_mode_mismatch" }, 503);
  }
  const signature = req.headers.get("x-razorpay-signature") || "";
  const raw = new Uint8Array(await req.arrayBuffer());
  if (!await validSignature(raw, signature, webhookSecret)) return json({ error: "invalid_signature" }, 401);

  let event: any;
  try { event = JSON.parse(new TextDecoder().decode(raw)); }
  catch { return json({ error: "invalid_json" }, 400); }
  if (event?.event !== "payment_link.paid") return json({ received: true, ignored: true });

  const eventLink = event?.payload?.payment_link?.entity;
  const linkId = eventLink?.id;
  const orderId = eventLink?.reference_id;
  if (!/^plink_[A-Za-z0-9]+$/.test(linkId || "") || !/^[0-9a-f-]{36}$/i.test(orderId || "")) {
    return json({ error: "invalid_link_reference" }, 400);
  }

  try {
    // Fetch the canonical paid state and captured payment from Razorpay before granting access.
    const auth = btoa(`${keyId}:${keySecret}`);
    const fetched = await fetch(`https://api.razorpay.com/v1/payment_links/${encodeURIComponent(linkId)}`, {
      headers: { Authorization: `Basic ${auth}` },
    });
    const link = await fetched.json();
    if (!fetched.ok) throw new Error("gateway_fetch_failed");
    if (link.id !== linkId || link.reference_id !== orderId || link.status !== "paid" ||
        !Number.isSafeInteger(link.amount) || link.amount < 100 || link.amount_paid !== link.amount || link.currency !== "INR") {
      return json({ error: "payment_not_fully_verified" }, 400);
    }
    const captured = Array.isArray(link.payments)
      ? link.payments.find((p: any) => p.status === "captured" && p.amount === link.amount)
      : null;
    const paymentId = captured?.payment_id;
    if (!/^pay_[A-Za-z0-9]+$/.test(paymentId || "")) throw new Error("captured_payment_missing");

    const result = await rpc(base, dbKey, {
      p_order_id: orderId,
      p_link_id: linkId,
      p_gateway_payment_id: paymentId,
      p_amount_paise: link.amount_paid,
      p_currency: link.currency,
      p_mode: mode,
    });
    return json({ received: true, result });
  } catch {
    // Return a retryable response so Razorpay can redeliver if the database/API is temporarily unavailable.
    return json({ error: "webhook_processing_failed" }, 500);
  }
});

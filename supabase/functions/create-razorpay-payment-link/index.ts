const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};
const uuidRe = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status, headers: { ...cors, "Content-Type": "application/json", "Cache-Control": "no-store" },
  });
}
function secretKey() {
  const direct = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") || Deno.env.get("SUPABASE_SECRET_KEY");
  if (direct) return direct;
  try {
    const keys = JSON.parse(Deno.env.get("SUPABASE_SECRET_KEYS") || "{}");
    return keys.default || "";
  } catch { return ""; }
}
function verifiedUserId(req: Request): string | null {
  // This function is deployed with verify_jwt=true; Supabase verifies the bearer JWT
  // before invoking it. We read only the verified subject claim here.
  const token = (req.headers.get("authorization") || "").replace(/^Bearer\s+/i, "");
  const parts = token.split(".");
  if (parts.length !== 3) return null;
  try {
    const payload = JSON.parse(atob(parts[1].replace(/-/g, "+").replace(/_/g, "/")));
    return payload.role === "authenticated" && uuidRe.test(payload.sub || "") ? payload.sub : null;
  } catch { return null; }
}
async function rpc(name: string, args: Record<string, unknown>, key: string, base: string) {
  const r = await fetch(`${base}/rest/v1/rpc/${name}`, {
    method: "POST",
    headers: { apikey: key, Authorization: `Bearer ${key}`, "Content-Type": "application/json" },
    body: JSON.stringify(args),
  });
  const text = await r.text();
  if (!r.ok) throw new Error(`database_${name}_${r.status}:${text.slice(0, 240)}`);
  return text ? JSON.parse(text) : null;
}
Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: cors });
  if (req.method !== "POST") return json({ error: "method_not_allowed" }, 405);
  const userId = verifiedUserId(req);
  if (!userId) return json({ error: "sign_in_required" }, 401);

  const base = Deno.env.get("SUPABASE_URL") || "";
  const key = secretKey();
  const keyId = Deno.env.get("RAZORPAY_KEY_ID") || "";
  const keySecret = Deno.env.get("RAZORPAY_KEY_SECRET") || "";
  if (!base || !key || !keyId || !keySecret) return json({ error: "payment_gateway_not_configured" }, 503);

  const mode = Deno.env.get("RAZORPAY_MODE") || "live";
  if (!["live", "test"].includes(mode) || !keyId.startsWith(`rzp_${mode}_`)) {
    return json({ error: "payment_gateway_mode_mismatch" }, 503);
  }

  let order: any;
  try {
    order = await rpc("privacy_create_gateway_order", { p_user_id: userId, p_mode: mode }, key, base);
  } catch (e) {
    const message = String(e);
    if (message.includes("manual payment proof")) return json({ error: "manual_payment_pending" }, 409);
    if (message.includes("Payment link is being prepared")) return json({ error: "payment_link_preparing" }, 409);
    if (message.includes("Verified, active customer")) return json({ error: "account_not_eligible" }, 403);
    return json({ error: "could_not_start_payment" }, 500);
  }

  if (order?.checkout_url) {
    return json({ order_id: order.id, checkout_url: order.checkout_url, mode, reused: true });
  }

  const orderId = order?.id;
  if (!uuidRe.test(orderId || "") || !Number.isSafeInteger(order?.amount_paise) || order.amount_paise < 100) return json({ error: "could_not_start_payment" }, 500);

  try {
    const basic = btoa(`${keyId}:${keySecret}`);
    const response = await fetch("https://api.razorpay.com/v1/payment_links", {
      method: "POST",
      headers: { Authorization: `Basic ${basic}`, "Content-Type": "application/json" },
      body: JSON.stringify({
        amount: order.amount_paise,
        currency: "INR",
        accept_partial: false,
        upi_link: false, // Standard hosted checkout keeps UPI, including Google Pay, alongside other payment methods.
        reference_id: orderId,
        description: "Privacy Chat monthly subscription",
        callback_url: "https://ktechclappia-sketch.github.io/Private-chate/privacy-chat-info/payment-return.html",
        callback_method: "get",
        expire_by: Math.floor(Date.now() / 1000) + 2700,
        reminder_enable: false,
        notify: { sms: false, email: false },
      }),
    });
    const link = await response.json();
    if (!response.ok || !/^plink_[A-Za-z0-9]+$/.test(link.id || "") || !/^https:\/\/rzp\.io\//.test(link.short_url || "")) {
      console.warn("Razorpay link creation failed", { status: response.status, code: link?.error?.code });
      await rpc("privacy_fail_gateway_order", { p_order_id: orderId }, key, base).catch(() => {});
      return json({ error: "gateway_link_creation_failed" }, 502);
    }

    await rpc("privacy_attach_gateway_link", {
      p_order_id: orderId,
      p_link_id: link.id,
      p_checkout_url: link.short_url,
    }, key, base);
    return json({ order_id: orderId, checkout_url: link.short_url, mode, reused: false });
  } catch {
    await rpc("privacy_fail_gateway_order", { p_order_id: orderId }, key, base).catch(() => {});
    return json({ error: "could_not_start_payment" }, 502);
  }
});

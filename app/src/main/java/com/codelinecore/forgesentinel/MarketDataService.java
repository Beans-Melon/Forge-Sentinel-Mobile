package com.codelinecore.forgesentinel;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Deterministic market data, FX conversion, caching, and pure-math valuation engine
 * for Gold (XAU), Silver (XAG), Platinum (XPT), Palladium (XPD), and Copper (XCU).
 */
public final class MarketDataService {
    public static final double GRAMS_PER_OZT = 31.1034768;
    public static final double GRAMS_PER_LB = 453.59237;
    public static final double GRAMS_PER_TOLA = 11.6638;
    public static final double GRAMS_PER_KG = 1000.0;
    public static final double QAR_FIXED_PEG = 3.64;

    private static final String PREFS = "fs_metals_market";

    public enum FeedMode {
        LIVE_API,
        CACHED_OFFLINE,
        MANUAL_OVERRIDE
    }

    public enum WeightUnit {
        GRAMS("g", 1.0),
        OZT("ozt", GRAMS_PER_OZT),
        TOLA("tola", GRAMS_PER_TOLA),
        KG("kg", GRAMS_PER_KG);

        public final String label;
        public final double gramsFactor;

        WeightUnit(String label, double gramsFactor) {
            this.label = label;
            this.gramsFactor = gramsFactor;
        }
    }

    public enum MakingMode {
        PER_GRAM("Per Gram"),
        PERCENTAGE("% Markup"),
        FLAT_FEE("Flat Fee");

        public final String label;

        MakingMode(String label) {
            this.label = label;
        }
    }

    public enum OverrideUnit {
        PER_GRAM("USD / g"),
        PER_OZT("USD / ozt"),
        PER_LB("USD / lb"),
        PER_KG("USD / kg");

        public final String label;

        OverrideUnit(String label) {
            this.label = label;
        }
    }

    public static final class PurityPreset {
        public final String label;
        public final double factor;

        public PurityPreset(String label, double factor) {
            this.label = label;
            this.factor = factor;
        }
    }

    public enum Metal {
        GOLD("XAU", "Gold", "LBMA Benchmark Reference", "https://api.gold-api.com/price/XAU",
                2650.0, false, 2,
                new PurityPreset[]{
                        new PurityPreset("24K", 0.999),
                        new PurityPreset("22K", 0.9167),
                        new PurityPreset("21K", 0.875),
                        new PurityPreset("18K", 0.750),
                        new PurityPreset("14K", 0.5833),
                        new PurityPreset("10K", 0.4167)
                }),
        SILVER("XAG", "Silver", "LBMA Benchmark Reference", "https://api.gold-api.com/price/XAG",
                31.50, false, 4,
                new PurityPreset[]{
                        new PurityPreset("999 Fine", 0.999),
                        new PurityPreset("958 Britannia", 0.958),
                        new PurityPreset("925 Sterling", 0.925),
                        new PurityPreset("900 Coin", 0.900),
                        new PurityPreset("800", 0.800)
                }),
        PLATINUM("XPT", "Platinum", "LPPM Benchmark Reference", "https://api.gold-api.com/price/XPT",
                960.0, false, 2,
                new PurityPreset[]{
                        new PurityPreset("999 Pure", 0.999),
                        new PurityPreset("950 Platinum", 0.950),
                        new PurityPreset("900 Platinum", 0.900),
                        new PurityPreset("850", 0.850)
                }),
        PALLADIUM("XPD", "Palladium", "LPPM Benchmark Reference", "https://api.gold-api.com/price/XPD",
                1020.0, false, 2,
                new PurityPreset[]{
                        new PurityPreset("999 Pure", 0.999),
                        new PurityPreset("950 Palladium", 0.950),
                        new PurityPreset("500", 0.500)
                }),
        COPPER("XCU", "Copper", "LME / COMEX Benchmark Reference", "https://api.gold-api.com/price/XCU",
                4.25, true, 4,
                new PurityPreset[]{
                        new PurityPreset("999 Pure Copper", 0.999),
                        new PurityPreset("880 Jeweler's Bronze", 0.880),
                        new PurityPreset("850 Red Brass", 0.850),
                        new PurityPreset("700 Yellow Brass", 0.700)
                });

        public final String symbol;
        public final String name;
        public final String benchmark;
        public final String endpoint;
        public final double defaultRawSpotUsd;
        public final boolean defaultPerPound;
        public final int gramDecimals;
        public final PurityPreset[] presets;

        Metal(String symbol, String name, String benchmark, String endpoint,
              double defaultRawSpotUsd, boolean defaultPerPound, int gramDecimals, PurityPreset[] presets) {
            this.symbol = symbol;
            this.name = name;
            this.benchmark = benchmark;
            this.endpoint = endpoint;
            this.defaultRawSpotUsd = defaultRawSpotUsd;
            this.defaultPerPound = defaultPerPound;
            this.gramDecimals = gramDecimals;
            this.presets = presets;
        }
    }

    public static final class MetalQuote {
        public String providerName;
        public String symbol;
        public String benchmark;
        public String endpoint;
        public long timestampMs;
        public double rawQuoteUsd;
        public String rawUnit;
        public double usdPerGram999;
        public FeedMode feedMode;
    }

    public static final class ValuationResult {
        public double grossWeightG;
        public double netWeightG;
        public double pureMetalG;
        public double rate999PerGramPrimary;
        public double baseMetalValuePrimary;
        public double makingTotalPrimary;
        public double vatAmountPrimary;
        public double finalTotalPrimary;
        public double allInPerGramPrimary;
    }

    private static final LinkedHashMap<String, String> ISO_CURRENCIES = new LinkedHashMap<>();
    static {
        ISO_CURRENCIES.put("QAR", "Qatari Riyal (Pegged 3.64)");
        ISO_CURRENCIES.put("USD", "US Dollar");
        ISO_CURRENCIES.put("PHP", "Philippine Peso");
        ISO_CURRENCIES.put("AED", "UAE Dirham");
        ISO_CURRENCIES.put("SAR", "Saudi Riyal");
        ISO_CURRENCIES.put("EUR", "Euro");
        ISO_CURRENCIES.put("GBP", "British Pound");
        ISO_CURRENCIES.put("INR", "Indian Rupee");
        ISO_CURRENCIES.put("JPY", "Japanese Yen");
        ISO_CURRENCIES.put("CAD", "Canadian Dollar");
        ISO_CURRENCIES.put("AUD", "Australian Dollar");
        ISO_CURRENCIES.put("SGD", "Singapore Dollar");
        ISO_CURRENCIES.put("KWD", "Kuwaiti Dinar");
        ISO_CURRENCIES.put("BHD", "Bahraini Dinar");
        ISO_CURRENCIES.put("OMR", "Omani Rial");
        ISO_CURRENCIES.put("CHF", "Swiss Franc");
        ISO_CURRENCIES.put("CNY", "Chinese Yuan");
        ISO_CURRENCIES.put("HKD", "Hong Kong Dollar");
        ISO_CURRENCIES.put("KRW", "South Korean Won");
        ISO_CURRENCIES.put("MYR", "Malaysian Ringgit");
        ISO_CURRENCIES.put("THB", "Thai Baht");
        ISO_CURRENCIES.put("IDR", "Indonesian Rupiah");
        ISO_CURRENCIES.put("PKR", "Pakistani Rupee");
        ISO_CURRENCIES.put("EGP", "Egyptian Pound");
        ISO_CURRENCIES.put("TRY", "Turkish Lira");
        ISO_CURRENCIES.put("ZAR", "South African Rand");
        ISO_CURRENCIES.put("BRL", "Brazilian Real");
        ISO_CURRENCIES.put("MXN", "Mexican Peso");
    }

    private static final Map<String, Double> DEFAULT_FX = new LinkedHashMap<>();
    static {
        DEFAULT_FX.put("USD", 1.0);
        DEFAULT_FX.put("QAR", QAR_FIXED_PEG);
        DEFAULT_FX.put("PHP", 58.20);
        DEFAULT_FX.put("AED", 3.6725);
        DEFAULT_FX.put("SAR", 3.75);
        DEFAULT_FX.put("EUR", 0.925);
        DEFAULT_FX.put("GBP", 0.785);
        DEFAULT_FX.put("INR", 84.50);
        DEFAULT_FX.put("JPY", 153.0);
        DEFAULT_FX.put("CAD", 1.40);
        DEFAULT_FX.put("AUD", 1.54);
        DEFAULT_FX.put("SGD", 1.34);
        DEFAULT_FX.put("KWD", 0.307);
        DEFAULT_FX.put("BHD", 0.376);
        DEFAULT_FX.put("OMR", 0.385);
        DEFAULT_FX.put("CHF", 0.88);
        DEFAULT_FX.put("CNY", 7.24);
        DEFAULT_FX.put("HKD", 7.78);
        DEFAULT_FX.put("KRW", 1390.0);
        DEFAULT_FX.put("MYR", 4.44);
        DEFAULT_FX.put("THB", 34.4);
        DEFAULT_FX.put("IDR", 15850.0);
        DEFAULT_FX.put("PKR", 278.0);
        DEFAULT_FX.put("EGP", 49.5);
        DEFAULT_FX.put("TRY", 34.6);
        DEFAULT_FX.put("ZAR", 18.1);
        DEFAULT_FX.put("BRL", 5.80);
        DEFAULT_FX.put("MXN", 20.2);
    }

    private final SharedPreferences prefs;
    private final Map<String, Double> liveFxRates = new LinkedHashMap<>(DEFAULT_FX);

    public MarketDataService(Context ctx) {
        this.prefs = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        loadCachedFx();
    }

    private void loadCachedFx() {
        try {
            String raw = prefs.getString("fx_cache_json", "");
            if (!raw.isEmpty()) {
                JSONObject o = new JSONObject(raw);
                Iterator<String> keys = o.keys();
                while (keys.hasNext()) {
                    String k = keys.next();
                    double v = o.optDouble(k, 0.0);
                    if (v > 0) liveFxRates.put(k, v);
                }
            }
        } catch (Exception ignored) {
        }
        liveFxRates.put("USD", 1.0);
        liveFxRates.put("QAR", QAR_FIXED_PEG);
    }

    public Map<String, String> getKnownIsoCurrencies() {
        LinkedHashMap<String, String> out = new LinkedHashMap<>(ISO_CURRENCIES);
        for (String code : liveFxRates.keySet()) {
            if (!out.containsKey(code)) {
                out.put(code, code);
            }
        }
        return Collections.unmodifiableMap(out);
    }

    public List<String> getPinnedCurrencies() {
        List<String> list = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs.getString("pinned_currencies", "[\"QAR\",\"PHP\",\"USD\"]"));
            for (int i = 0; i < arr.length(); i++) {
                String c = arr.optString(i, "").toUpperCase(Locale.US);
                if (!c.isEmpty() && !list.contains(c)) list.add(c);
            }
        } catch (Exception ignored) {
        }
        if (list.isEmpty()) {
            list.addAll(Arrays.asList("QAR", "PHP", "USD"));
        }
        return list;
    }

    public void setPinnedCurrencies(List<String> currencies) {
        JSONArray arr = new JSONArray();
        for (String c : currencies) {
            if (c != null && !c.trim().isEmpty()) {
                arr.put(c.trim().toUpperCase(Locale.US));
            }
        }
        prefs.edit().putString("pinned_currencies", arr.toString()).apply();
    }

    public String getPrimaryCurrency() {
        return prefs.getString("primary_currency", "QAR");
    }

    public void setPrimaryCurrency(String code) {
        prefs.edit().putString("primary_currency", code.toUpperCase(Locale.US)).apply();
    }

    public double getFxRate(String currency) {
        String c = currency.toUpperCase(Locale.US);
        double override = getManualFxOverride(c);
        if (override > 0) return override;
        if ("QAR".equals(c)) return QAR_FIXED_PEG;
        if ("USD".equals(c)) return 1.0;
        Double v = liveFxRates.get(c);
        return (v != null && v > 0) ? v : 1.0;
    }

    public double getManualFxOverride(String currency) {
        return Double.longBitsToDouble(prefs.getLong("fx_ovr_" + currency.toUpperCase(Locale.US),
                Double.doubleToRawLongBits(0.0)));
    }

    public void setManualFxOverride(String currency, double rateOrZeroToClear) {
        String key = "fx_ovr_" + currency.toUpperCase(Locale.US);
        if (rateOrZeroToClear <= 0) {
            prefs.edit().remove(key).apply();
        } else {
            prefs.edit().putLong(key, Double.doubleToRawLongBits(rateOrZeroToClear)).apply();
        }
    }

    public boolean hasManualFxOverride(String currency) {
        return getManualFxOverride(currency) > 0;
    }

    public long getFxTimestampMs() {
        return prefs.getLong("fx_timestamp", 0L);
    }

    public void setManualMetalOverride(Metal metal, double valueUsd, OverrideUnit unit) {
        if (valueUsd <= 0) {
            prefs.edit().remove("metal_ovr_val_" + metal.symbol).remove("metal_ovr_unit_" + metal.symbol).apply();
            return;
        }
        prefs.edit()
                .putLong("metal_ovr_val_" + metal.symbol, Double.doubleToRawLongBits(valueUsd))
                .putString("metal_ovr_unit_" + metal.symbol, unit.name())
                .apply();
    }

    public void clearManualMetalOverride(Metal metal) {
        prefs.edit().remove("metal_ovr_val_" + metal.symbol).remove("metal_ovr_unit_" + metal.symbol).apply();
    }

    public MetalQuote getQuote(Metal metal) {
        MetalQuote q = new MetalQuote();
        q.symbol = metal.symbol;
        q.benchmark = metal.benchmark;
        q.endpoint = metal.endpoint;

        double ovrVal = Double.longBitsToDouble(prefs.getLong("metal_ovr_val_" + metal.symbol,
                Double.doubleToRawLongBits(0.0)));
        if (ovrVal > 0) {
            String unitName = prefs.getString("metal_ovr_unit_" + metal.symbol, OverrideUnit.PER_GRAM.name());
            OverrideUnit unit;
            try {
                unit = OverrideUnit.valueOf(unitName);
            } catch (Exception e) {
                unit = OverrideUnit.PER_GRAM;
            }
            q.providerName = "MANUAL BOARD OVERRIDE";
            q.feedMode = FeedMode.MANUAL_OVERRIDE;
            q.rawQuoteUsd = ovrVal;
            q.rawUnit = unit.label;
            q.timestampMs = System.currentTimeMillis();
            q.usdPerGram999 = normalizeToUsdPerGram(ovrVal, unit);
            return q;
        }

        String cachedRaw = prefs.getString("quote_" + metal.symbol, "");
        if (!cachedRaw.isEmpty()) {
            try {
                JSONObject o = new JSONObject(cachedRaw);
                q.providerName = o.optString("provider", "GOLD-API");
                q.rawQuoteUsd = o.optDouble("raw", metal.defaultRawSpotUsd);
                q.rawUnit = o.optString("unit", metal.defaultPerPound ? "lb" : "ozt");
                q.usdPerGram999 = o.optDouble("usd_g", 0.0);
                q.timestampMs = o.optLong("ts", 0L);
                String mode = o.optString("mode", FeedMode.CACHED_OFFLINE.name());
                q.feedMode = FeedMode.valueOf(mode);
                if (q.usdPerGram999 > 0) return q;
            } catch (Exception ignored) {
            }
        }

        q.providerName = "CACHED BENCHMARK";
        q.feedMode = FeedMode.CACHED_OFFLINE;
        q.rawQuoteUsd = metal.defaultRawSpotUsd;
        q.rawUnit = metal.defaultPerPound ? "lb" : "ozt";
        q.usdPerGram999 = metal.defaultPerPound
                ? (metal.defaultRawSpotUsd / GRAMS_PER_LB)
                : (metal.defaultRawSpotUsd / GRAMS_PER_OZT);
        q.timestampMs = 0L;
        return q;
    }

    public static double normalizeToUsdPerGram(double value, OverrideUnit unit) {
        if (unit == OverrideUnit.PER_OZT) return value / GRAMS_PER_OZT;
        if (unit == OverrideUnit.PER_LB) return value / GRAMS_PER_LB;
        if (unit == OverrideUnit.PER_KG) return value / GRAMS_PER_KG;
        return value;
    }

    /**
     * Fetches live XAU, XAG, XPT, XPD, XCU spot quotes and USD FX rates synchronously (call off main thread).
     */
    public boolean refreshAllLiveFeeds() {
        boolean anySuccess = false;
        long now = System.currentTimeMillis();

        for (Metal m : Metal.values()) {
            if (m == Metal.COPPER) {
                if (fetchCopperLive(now)) anySuccess = true;
            } else {
                if (fetchGoldApiMetal(m, now)) anySuccess = true;
            }
        }
        if (fetchLiveFx(now)) anySuccess = true;
        return anySuccess;
    }

    private boolean fetchGoldApiMetal(Metal metal, long now) {
        try {
            String body = httpGet(metal.endpoint);
            JSONObject obj = new JSONObject(body);
            double price = obj.optDouble("price", 0.0);
            if (price <= 0) return false;
            double usdPerG = price / GRAMS_PER_OZT;
            saveCachedQuote(metal, "GOLD-API", price, "ozt", usdPerG, now, FeedMode.LIVE_API);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private boolean fetchCopperLive(long now) {
        try {
            String body = httpGet(Metal.COPPER.endpoint);
            JSONObject obj = new JSONObject(body);
            double price = obj.optDouble("price", 0.0);
            if (price > 0) {
                // gold-api returns XCU per troy ounce when available
                double usdPerG = price / GRAMS_PER_OZT;
                saveCachedQuote(Metal.COPPER, "GOLD-API", price, "ozt", usdPerG, now, FeedMode.LIVE_API);
                return true;
            }
        } catch (Exception ignored) {
        }
        // Fallback keyless COMEX HG=F copper futures quote (USD per pound)
        try {
            String body = httpGet("https://query1.finance.yahoo.com/v8/finance/chart/HG=F?interval=1d&range=1d");
            JSONObject root = new JSONObject(body);
            JSONArray res = root.getJSONObject("chart").getJSONArray("result");
            double priceLb = res.getJSONObject(0).getJSONObject("meta").optDouble("regularMarketPrice", 0.0);
            if (priceLb > 0) {
                double usdPerG = priceLb / GRAMS_PER_LB;
                saveCachedQuote(Metal.COPPER, "COMEX HG=F", priceLb, "lb", usdPerG, now, FeedMode.LIVE_API);
                return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private boolean fetchLiveFx(long now) {
        try {
            String body = httpGet("https://open.er-api.com/v6/latest/USD");
            JSONObject root = new JSONObject(body);
            JSONObject rates = root.getJSONObject("rates");
            JSONObject cacheObj = new JSONObject();
            Iterator<String> keys = rates.keys();
            while (keys.hasNext()) {
                String k = keys.next().toUpperCase(Locale.US);
                double v = rates.optDouble(k, 0.0);
                if (v > 0) {
                    if ("QAR".equals(k)) v = QAR_FIXED_PEG;
                    liveFxRates.put(k, v);
                    cacheObj.put(k, v);
                }
            }
            liveFxRates.put("USD", 1.0);
            liveFxRates.put("QAR", QAR_FIXED_PEG);
            cacheObj.put("USD", 1.0);
            cacheObj.put("QAR", QAR_FIXED_PEG);

            prefs.edit()
                    .putString("fx_cache_json", cacheObj.toString())
                    .putLong("fx_timestamp", now)
                    .apply();
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private void saveCachedQuote(Metal metal, String provider, double raw, String unit,
                                 double usdPerG, long ts, FeedMode mode) {
        try {
            JSONObject o = new JSONObject();
            o.put("provider", provider);
            o.put("raw", raw);
            o.put("unit", unit);
            o.put("usd_g", usdPerG);
            o.put("ts", ts);
            o.put("mode", mode.name());
            prefs.edit().putString("quote_" + metal.symbol, o.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    private static String httpGet(String urlStr) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(7000);
        conn.setReadTimeout(7000);
        conn.setRequestProperty("User-Agent", "ForgeSentinelMobile/1.0");
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            return sb.toString();
        } finally {
            conn.disconnect();
        }
    }

    // --- Deterministic Pure-Math Valuation Engine ---

    public ValuationResult computeValuation(
            Metal metal,
            double grossWeight,
            WeightUnit unit,
            double stoneDeductionG,
            double purityFactor,
            MakingMode makingMode,
            double makingInput,
            double vatPercent,
            String primaryCurrency) {
        ValuationResult res = new ValuationResult();
        double safeGrossG = Math.max(0.0, grossWeight) * unit.gramsFactor;
        double safeDeductG = Math.max(0.0, stoneDeductionG);
        double netG = Math.max(0.0, safeGrossG - safeDeductG);
        double clampedPurity = Math.max(0.0, Math.min(1.0, purityFactor));

        MetalQuote q = getQuote(metal);
        double fxPrimary = getFxRate(primaryCurrency);
        double rate999Primary = q.usdPerGram999 * fxPrimary;

        double pureG = netG * clampedPurity;
        double baseVal = pureG * rate999Primary;

        double makingTotal;
        if (makingMode == MakingMode.PER_GRAM) {
            makingTotal = netG * Math.max(0.0, makingInput);
        } else if (makingMode == MakingMode.PERCENTAGE) {
            makingTotal = baseVal * (Math.max(0.0, makingInput) / 100.0);
        } else {
            makingTotal = Math.max(0.0, makingInput);
        }

        double subtotal = baseVal + makingTotal;
        double vatRate = Math.max(0.0, vatPercent) / 100.0;
        double vatAmt = subtotal * vatRate;
        double total = subtotal + vatAmt;

        res.grossWeightG = safeGrossG;
        res.netWeightG = netG;
        res.pureMetalG = pureG;
        res.rate999PerGramPrimary = rate999Primary;
        res.baseMetalValuePrimary = baseVal;
        res.makingTotalPrimary = makingTotal;
        res.vatAmountPrimary = vatAmt;
        res.finalTotalPrimary = total;
        res.allInPerGramPrimary = netG > 0.0 ? (total / netG) : 0.0;
        return res;
    }

    public double convertAmount(double amountInPrimary, String primaryCurrency, String targetCurrency) {
        double fxFrom = getFxRate(primaryCurrency);
        double fxTo = getFxRate(targetCurrency);
        if (fxFrom <= 0) return amountInPrimary;
        return (amountInPrimary / fxFrom) * fxTo;
    }

    public static void saveSyncedInstallmentContext(
            Context ctx, double finalTotalPrimary, String primaryCurrency, String metalPurityLabel) {
        ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putLong("sync_total", Double.doubleToRawLongBits(Math.max(0.0, finalTotalPrimary)))
                .putString("sync_currency", primaryCurrency)
                .putString("sync_label", metalPurityLabel)
                .apply();
    }

    public static double getSyncedTotal(Context ctx) {
        return Double.longBitsToDouble(ctx.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getLong("sync_total", Double.doubleToRawLongBits(0.0)));
    }

    public static String getSyncedCurrency(Context ctx) {
        return ctx.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString("sync_currency", "QAR");
    }

    public static String getSyncedLabel(Context ctx) {
        return ctx.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString("sync_label", "Gold • 24K (0.999)");
    }
}

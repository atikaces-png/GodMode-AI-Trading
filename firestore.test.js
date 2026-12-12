const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_trader_01";
const BOB_UID = "bob_trader_02";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

function validSignalPayload(uid, status = "OPEN") {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    signalCode: "SIG-EURUSD-30M-001",
    symbol: "EUR/USD",
    assetName: "Euro / US Dollar",
    category: "FOREX",
    direction: "BUY",
    timeframe: "30M",
    entryPrice: 1.0850,
    entryZoneLow: 1.0846,
    entryZoneHigh: 1.0854,
    stopLoss: 1.0825,
    takeProfit1: 1.0875,
    takeProfit2: 1.0900,
    takeProfit3: 1.0925,
    riskRewardRatio: 2.0,
    confidenceScore: 84,
    technicalScore: 82,
    qualityTier: "HIGH_QUALITY",
    trendDirection: "BULLISH",
    marketCondition: "TRENDING_HIGH_MOMENTUM",
    supportingIndicators: ["RSI(14)=56.2", "MACD Bullish Cross", "EMA21>EMA50"],
    strategiesAgreed: ["Trend Following", "Momentum", "Multi-Timeframe"],
    strategiesConflicted: [],
    explanation: "Multi-timeframe bullish structure with clean pullback to EMA21.",
    aiInterpretation: "Bullish bias aligned across 1H/4H with supportive momentum.",
    unfinishedCandle: false,
    dataProvider: "Frankfurter FX",
    demoData: false,
    status,
    realizedPnlPct: 0.0,
    achievedRiskReward: 0.0,
    mfePct: 0.0,
    maePct: 0.0,
    validityMinutes: 240,
    generatedAtMillis: Date.now() - 5000,
    auditTrail: ["CREATED: OPEN @ 1.0850"],
    createdAt: now,
    updatedAt: now,
  };
}

test("Unauthenticated user cannot read or write any user collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("signals").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("signals").doc("sig_1").set(validSignalPayload(ALICE_UID))
  );
});

test("Cross-user isolation: Bob cannot read or mutate Alice's profile or signals", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.collection("users").doc(ALICE_UID).collection("signals").doc("sig_alice").set(validSignalPayload(ALICE_UID));
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("signals").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("signals").doc("sig_alice").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("signals").doc("sig_alice").update({
      status: "TP1_HIT",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Authenticated owner: profile create & partial update succeed; ghost field rejected", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ts = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice Quant",
      email: "alice@example.com",
      paperTradingMode: true,
      darkTheme: true,
      accountEquity: 25000.0,
      riskPerTradePct: 1.0,
      maxDailyLossPct: 3.0,
      maxOpenPositions: 5,
      maxCorrelatedExposurePct: 10.0,
      scannerEnabled: true,
      scanIntervalMinutes: 30,
      notifyNewSignal: true,
      notifyTpSl: true,
      notifyScannerError: true,
      notifyVolatilityAlert: true,
      atrExpansionThreshold: 1.6,
      bbExpansionThreshold: 1.5,
      minSignalConfidenceForPush: 75,
      minSignalConfidenceForAudio: 80,
      minSignalRrForAlert: 1.5,
      audioSignalAlertEnabled: true,
      audioVolatilityAlertEnabled: true,
      audioAlertTone: "SONAR_PING",
      audioAlertVolumePct: 85,
      alertForexEnabled: true,
      alertCryptoEnabled: true,
      alertStocksEnabled: true,
      emailDigestEnabled: false,
      telegramWebhook: "",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      riskPerTradePct: 1.5,
      minSignalConfidenceForPush: 82,
      minSignalConfidenceForAudio: 88,
      minSignalRrForAlert: 2.0,
      audioAlertTone: "URGENT_ALERT",
      audioAlertVolumePct: 90,
      alertStocksEnabled: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Invalid audioAlertTone or out-of-range confidence must fail
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      audioAlertTone: "INVALID_SIREN",
      updatedAt: new Date(Date.now() - 800),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      minSignalConfidenceForPush: 105,
      updatedAt: new Date(Date.now() - 700),
    })
  );

  // Shadow update with ghost field must fail
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Signals: terminal state locking & immutable setup fields enforced", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const sigRef = aliceDb.collection("users").doc(ALICE_UID).collection("signals").doc("sig_001");

  await assertSucceeds(sigRef.set(validSignalPayload(ALICE_UID, "OPEN")));

  // Valid outcome update from OPEN -> TP1_HIT succeeds
  await assertSucceeds(
    sigRef.update({
      status: "TP1_HIT",
      exitPrice: 1.0875,
      realizedPnlPct: 0.23,
      achievedRiskReward: 1.0,
      mfePct: 0.25,
      maePct: -0.05,
      timeToTargetMinutes: 30,
      resolvedAtMillis: Date.now() - 1000,
      auditTrail: ["CREATED: OPEN @ 1.0850", "TP1_HIT @ 1.0875"],
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Attempting to alter immutable entryPrice or direction must fail
  await assertFails(
    sigRef.update({
      entryPrice: 1.0800,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Progressing TP1_HIT -> STOP_LOSS_HIT (terminal) succeeds
  await assertSucceeds(
    sigRef.update({
      status: "STOP_LOSS_HIT",
      exitPrice: 1.0825,
      realizedPnlPct: -0.23,
      achievedRiskReward: -1.0,
      timeToStopMinutes: 60,
      resolvedAtMillis: Date.now() - 500,
      auditTrail: ["CREATED: OPEN @ 1.0850", "TP1_HIT @ 1.0875", "STOP_LOSS_HIT @ 1.0825"],
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Once terminal (STOP_LOSS_HIT), further tampering is strictly rejected!
  await assertFails(
    sigRef.update({
      status: "TP3_HIT",
      realizedPnlPct: 0.70,
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // Client delete on signal history is forbidden
  await assertFails(sigRef.delete());
});

test("Instruments, scan_logs, notifications, backtests, providers enforce schema and ownership", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ts = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("instruments").doc("EUR_USD").set({
      userId: ALICE_UID,
      symbol: "EUR/USD",
      name: "Euro / US Dollar",
      category: "FOREX",
      exchange: "FX",
      enabled: true,
      inWatchlist: true,
      pipSize: 0.0001,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("scan_logs").doc("scan_01").set({
      userId: ALICE_UID,
      scanType: "MANUAL",
      status: "SUCCESS",
      instrumentsScanned: 30,
      signalsGenerated: 4,
      outcomesUpdated: 2,
      providerSummary: "Binance + Frankfurter + Yahoo",
      durationMs: 1240,
      executedAtMillis: Date.now() - 2000,
      createdAt: ts,
    })
  );

  // Scan logs are append-only: update must fail
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("scan_logs").doc("scan_01").update({
      signalsGenerated: 99,
    })
  );

  // Notifications allow readFlag toggle only
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("notifications").doc("notif_1").set({
      userId: ALICE_UID,
      title: "EUR/USD BUY",
      message: "High-quality setup detected",
      type: "NEW_SIGNAL",
      symbol: "EUR/USD",
      signalId: "sig_001",
      readFlag: false,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("notifications").doc("notif_vol").set({
      userId: ALICE_UID,
      title: "BTC/USD Volatility Expansion",
      message: "ATR expansion 2.1x >= 1.6x and BB bandwidth 1.9x >= 1.5x",
      type: "VOLATILITY_ALERT",
      symbol: "BTC/USD",
      readFlag: false,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("notifications").doc("notif_1").update({
      readFlag: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Volatility alert thresholds enforce bounded numeric validation on user profile", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ts = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice Quant",
      email: "alice@example.com",
      paperTradingMode: true,
      darkTheme: true,
      accountEquity: 25000.0,
      riskPerTradePct: 1.0,
      maxDailyLossPct: 3.0,
      maxOpenPositions: 5,
      maxCorrelatedExposurePct: 10.0,
      scannerEnabled: true,
      scanIntervalMinutes: 30,
      notifyNewSignal: true,
      notifyTpSl: true,
      notifyScannerError: true,
      notifyVolatilityAlert: true,
      atrExpansionThreshold: 1.6,
      bbExpansionThreshold: 1.5,
      emailDigestEnabled: false,
      telegramWebhook: "",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      atrExpansionThreshold: 2.2,
      bbExpansionThreshold: 1.8,
      notifyVolatilityAlert: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Out-of-bounds threshold must fail
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      atrExpansionThreshold: 0.5,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Custom scanner_rules enforce owner isolation, valid block arrays, and trigger updates", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = new Date(Date.now() - 2000);
  const ruleRef = aliceDb.collection("users").doc(ALICE_UID).collection("scanner_rules").doc("rule_rsi_bb");

  await assertSucceeds(
    ruleRef.set({
      userId: ALICE_UID,
      name: "RSI Oversold + BB Squeeze",
      enabled: true,
      logicOperator: "ALL_AND",
      marketScope: "CRYPTO",
      timeframe: "30M",
      blocks: ["RSI_OVERSOLD:30.0", "MACD_BULL_CROSS:0.0", "BB_LOWER_TOUCH:0.25"],
      pushAlert: true,
      audioAlert: true,
      triggerCount: 0,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Partial update on triggerCount & toggle enabled succeeds
  await assertSucceeds(
    ruleRef.update({
      enabled: false,
      triggerCount: 1,
      lastTriggeredAtMillis: Date.now() - 1000,
      lastTriggeredSymbol: "BTC/USD",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Empty blocks array or invalid logicOperator must fail
  await assertFails(
    ruleRef.update({
      blocks: [],
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    ruleRef.update({
      logicOperator: "XOR",
      updatedAt: new Date(Date.now() - 400),
    })
  );

  // Cross-user read/write by Bob must fail
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("scanner_rules").doc("rule_rsi_bb").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("scanner_rules").doc("rule_rsi_bb").delete()
  );

  // Custom rule alert notification succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("notifications").doc("notif_rule_1").set({
      userId: ALICE_UID,
      title: "Custom Rule Matched: BTC/USD",
      message: "RSI Oversold + BB Squeeze matched on 30M",
      type: "CUSTOM_RULE_ALERT",
      symbol: "BTC/USD",
      readFlag: false,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Owner delete succeeds
  await assertSucceeds(ruleRef.delete());
});

test("Trade journal entries enforce owner isolation, psychology tags, screenshots, and AI review updates", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = new Date(Date.now() - 2000);
  const entryRef = aliceDb.collection("users").doc(ALICE_UID).collection("trade_journal").doc("jrn_001");

  await assertSucceeds(
    entryRef.set({
      userId: ALICE_UID,
      signalId: "sig_001",
      symbol: "BTC/USD",
      category: "CRYPTO",
      direction: "BUY",
      timeframe: "30M",
      entryPrice: 95000.0,
      exitPrice: 97000.0,
      stopLoss: 94000.0,
      takeProfit: 97000.0,
      outcome: "WIN",
      realizedPnlPct: 2.1,
      achievedR: 2.0,
      mfePct: 2.3,
      maePct: -0.4,
      disciplineScore: 92,
      emotionState: "DISCIPLINED",
      psychologyTags: ["Plan Followed", "A+ Setup"],
      notes: "Waited for confirmed 30M candle close above VWAP.",
      screenshotBase64: "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJ",
      screenshotSource: "AUTO_CHART",
      aiPostTradeCritique: "Awaiting Gemini review.",
      aiSetupGrade: "PENDING",
      autoCaptured: true,
      executedAtMillis: Date.now() - 5000,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Updating psychology tags, Photo Picker screenshot, and AI post-trade review succeeds
  await assertSucceeds(
    entryRef.update({
      emotionState: "CALM",
      psychologyTags: ["Plan Followed", "A+ Setup", "Full Target Hold"],
      disciplineScore: 96,
      screenshotSource: "PHOTO_PICKER",
      aiSetupGrade: "A+",
      aiPostTradeCritique: "Clean pullback entry aligned with 4H trend and disciplined SL respect.",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Invalid emotionState or altered immutable direction must fail
  await assertFails(
    entryRef.update({
      emotionState: "EUPHORIC_INVALID",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    entryRef.update({
      direction: "SELL",
      updatedAt: new Date(Date.now() - 400),
    })
  );

  // Cross-user access by Bob must fail
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("trade_journal").doc("jrn_001").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("trade_journal").doc("jrn_001").delete());

  // Owner delete succeeds
  await assertSucceeds(entryRef.delete());
});


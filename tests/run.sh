#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
OUT=$(mktemp -d); trap 'rm -rf "$OUT"' EXIT
javac --release 17 -d "$OUT" app/src/main/java/fr/levif/rikomobile/SignalEngine.java app/src/main/java/fr/levif/rikomobile/OrderDraft.java tests/EngineTest.java tests/OrderDraftTest.java app/src/main/java/fr/levif/rikomobile/ExecutionLifecycle.java tests/ExecutionLifecycleTest.java app/src/main/java/fr/levif/rikomobile/SignalCommand.java tests/SignalCommandTest.java app/src/main/java/fr/levif/rikomobile/ExecutionDispatcher.java tests/ExecutionDispatcherTest.java app/src/main/java/fr/levif/rikomobile/ChannelFilter.java tests/ChannelFilterTest.java app/src/main/java/fr/levif/rikomobile/PositionAssociation.java tests/PositionAssociationTest.java tests/StopRegressionTest.java app/src/main/java/fr/levif/rikomobile/ManagementPlan.java tests/ManagementPlanTest.java app/src/main/java/fr/levif/rikomobile/ManagementDispatch.java tests/ManagementDispatchTest.java app/src/main/java/fr/levif/rikomobile/PartialPolicy.java tests/PartialPolicyTest.java app/src/main/java/fr/levif/rikomobile/BrokerSymbols.java tests/BrokerSymbolsTest.java app/src/main/java/fr/levif/rikomobile/ManagementContext.java tests/ManagementContextTest.java app/src/main/java/fr/levif/rikomobile/ObservedSymbolSpec.java tests/ObservedSymbolSpecTest.java app/src/main/java/fr/levif/rikomobile/SignalReplay.java tests/SignalReplayTest.java tests/EssentialCopyCycleTest.java app/src/main/java/fr/levif/rikomobile/RiskBudget.java app/src/main/java/fr/levif/rikomobile/TargetAllocation.java app/src/main/java/fr/levif/rikomobile/HistoricalTradeReplay.java tests/AdvancedOfflineTest.java app/src/main/java/fr/levif/rikomobile/HistoricalBatch.java tests/HistoricalBatchTest.java app/src/main/java/fr/levif/rikomobile/EditedSignal.java tests/EditedSignalTest.java app/src/main/java/fr/levif/rikomobile/PendingJournalPolicy.java tests/PendingJournalPolicyTest.java app/src/main/java/fr/levif/rikomobile/MultiTargetSignal.java tests/MultiTargetSignalTest.java app/src/main/java/fr/levif/rikomobile/ZoneSignal.java tests/ZoneSignalTest.java app/src/main/java/fr/levif/rikomobile/ContinuityPolicy.java tests/ContinuityPolicyTest.java
java -cp "$OUT" fr.levif.rikomobile.EngineTest
java -cp "$OUT" fr.levif.rikomobile.OrderDraftTest

java -cp "$OUT" fr.levif.rikomobile.ExecutionLifecycleTest

java -cp "$OUT" fr.levif.rikomobile.SignalCommandTest

java -cp "$OUT" fr.levif.rikomobile.ExecutionDispatcherTest

java -cp "$OUT" fr.levif.rikomobile.ChannelFilterTest

java -cp "$OUT" fr.levif.rikomobile.PositionAssociationTest
java -cp "$OUT" fr.levif.rikomobile.StopRegressionTest

java -cp "$OUT" fr.levif.rikomobile.ManagementPlanTest

java -cp "$OUT" fr.levif.rikomobile.ManagementDispatchTest

java -cp "$OUT" fr.levif.rikomobile.PartialPolicyTest

java -cp "$OUT" fr.levif.rikomobile.BrokerSymbolsTest

java -cp "$OUT" fr.levif.rikomobile.ManagementContextTest

java -cp "$OUT" fr.levif.rikomobile.ObservedSymbolSpecTest

java -cp "$OUT" fr.levif.rikomobile.SignalReplayTest

java -cp "$OUT" fr.levif.rikomobile.EssentialCopyCycleTest

java -cp "$OUT" fr.levif.rikomobile.AdvancedOfflineTest

java -cp "$OUT" fr.levif.rikomobile.HistoricalBatchTest

java -cp "$OUT" fr.levif.rikomobile.EditedSignalTest

java -cp "$OUT" fr.levif.rikomobile.PendingJournalPolicyTest

java -cp "$OUT" fr.levif.rikomobile.MultiTargetSignalTest

java -cp "$OUT" fr.levif.rikomobile.ZoneSignalTest

java -cp "$OUT" fr.levif.rikomobile.ContinuityPolicyTest

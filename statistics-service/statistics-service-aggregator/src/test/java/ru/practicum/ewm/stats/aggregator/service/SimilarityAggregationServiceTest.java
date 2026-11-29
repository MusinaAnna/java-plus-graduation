package ru.practicum.ewm.stats.aggregator.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import ru.practicum.ewm.stats.avro.ActionTypeAvro;
import ru.practicum.ewm.stats.avro.ActionWeights;
import ru.practicum.ewm.stats.avro.EventSimilarityAvro;
import ru.practicum.ewm.stats.avro.UserActionAvro;

class SimilarityAggregationServiceTest {

    private final ActionWeights actionWeights = new ActionWeights(0.4, 0.8, 1.0);
    private final SimilarityAggregationService service = new SimilarityAggregationService(actionWeights);

    @Test
    void followsWeightedSimilarityExample() {
        commit(1, 1, ActionTypeAvro.LIKE);
        commit(2, 1, ActionTypeAvro.LIKE);
        commit(4, 1, ActionTypeAvro.REGISTER);
        List<EventSimilarityAvro> result = commit(2, 2, ActionTypeAvro.REGISTER);
        assertEquals(1, result.size());
        assertEquals(1L, result.get(0).getEventA());
        assertEquals(2L, result.get(0).getEventB());
        assertEquals(0.8 / Math.sqrt(2.8 * 0.8), result.get(0).getScore(), 0.000001);
        assertTrue(commit(3, 2, ActionTypeAvro.LIKE).isEmpty());
        assertTrue(commit(5, 2, ActionTypeAvro.LIKE).isEmpty());
    }

    @Test
    void updatesDenominatorEvenWhenSharedMinimumDoesNotChange() {
        commit(1, 1, ActionTypeAvro.LIKE);
        commit(2, 1, ActionTypeAvro.LIKE);
        commit(4, 1, ActionTypeAvro.REGISTER);
        commit(2, 4, ActionTypeAvro.VIEW);
        commit(4, 4, ActionTypeAvro.VIEW);
        commit(5, 4, ActionTypeAvro.VIEW);

        List<EventSimilarityAvro> result = commit(4, 1, ActionTypeAvro.LIKE);
        EventSimilarityAvro similarity = result.stream()
                .filter(item -> item.getEventA() == 1 && item.getEventB() == 4)
                .findFirst().orElseThrow();
        assertEquals(0.8 / Math.sqrt(3.0 * 1.2), similarity.getScore(), 0.000001);
    }

    @Test
    void publishesOnlyPairsWithCurrentUserInteractionOnBothEvents() {
        commit(8, 9, ActionTypeAvro.REGISTER);
        assertEquals(1, commit(8, 13, ActionTypeAvro.REGISTER).size());
        assertTrue(commit(4, 9, ActionTypeAvro.REGISTER).isEmpty());
        commit(3, 12, ActionTypeAvro.VIEW);

        List<EventSimilarityAvro> result = commit(4, 6, ActionTypeAvro.REGISTER);
        assertEquals(1, result.size());
        assertEquals(6L, result.get(0).getEventA());
        assertEquals(9L, result.get(0).getEventB());
        assertTrue(commit(6, 13, ActionTypeAvro.REGISTER).isEmpty());
    }

    @Test
    void updatesSimilarityAfterSharedUserActionWeightIncreases() {
        commit(4, 9, ActionTypeAvro.REGISTER);
        commit(4, 6, ActionTypeAvro.REGISTER);
        assertTrue(commit(8, 9, ActionTypeAvro.REGISTER).isEmpty());

        List<EventSimilarityAvro> result = commit(4, 6, ActionTypeAvro.LIKE);
        assertEquals(1, result.size());
        assertEquals(6L, result.get(0).getEventA());
        assertEquals(9L, result.get(0).getEventB());
        assertEquals(0.8 / Math.sqrt(1.0 * 1.6), result.get(0).getScore(), 0.000001);
    }

    @Test
    void ignoresRepeatsAndLowerWeightActions() {
        commit(1, 1, ActionTypeAvro.LIKE);
        assertTrue(commit(1, 1, ActionTypeAvro.VIEW).isEmpty());
        assertTrue(commit(1, 1, ActionTypeAvro.REGISTER).isEmpty());
        assertTrue(commit(1, 1, ActionTypeAvro.LIKE).isEmpty());
    }

    @Test
    void skipsUnrelatedPairsAndUsesCanonicalOrderWhenUsersOverlap() {
        commit(10, 20, ActionTypeAvro.VIEW);
        assertTrue(commit(11, 3, ActionTypeAvro.LIKE).isEmpty());
        List<EventSimilarityAvro> result = commit(10, 3, ActionTypeAvro.VIEW);
        assertEquals(1, result.size());
        assertEquals(3L, result.get(0).getEventA());
        assertEquals(20L, result.get(0).getEventB());
        assertTrue(result.get(0).getScore() > 0);
    }

    @Test
    void stateIsNotChangedUntilUpdateIsCommitted() {
        commit(1, 1, ActionTypeAvro.VIEW);
        UserActionAvro newAction = action(2, 1, ActionTypeAvro.LIKE);
        var first = service.prepare(newAction);
        var second = service.prepare(newAction);
        assertEquals(first.similarities().size(), second.similarities().size());
        service.commit(first);
        assertTrue(service.prepare(newAction).similarities().isEmpty());
    }

    @Test
    void sharedActionWeightsHaveExpectedOrder() {
        assertEquals(0.4, actionWeights.weight(ActionTypeAvro.VIEW));
        assertEquals(0.8, actionWeights.weight(ActionTypeAvro.REGISTER));
        assertEquals(1.0, actionWeights.weight(ActionTypeAvro.LIKE));
    }

    @Test
    void acceptsConfiguredWeightsWithoutChangingActionPrecedence() {
        ActionWeights configured = new ActionWeights(0.2, 0.6, 0.9);
        assertEquals(0.2, configured.weight(ActionTypeAvro.VIEW));
        assertEquals(0.6, configured.weight(ActionTypeAvro.REGISTER));
        assertEquals(0.9, configured.weight(ActionTypeAvro.LIKE));
    }

    @Test
    void rejectsWeightsWithInvalidActionPrecedence() {
        assertThrows(IllegalArgumentException.class, () -> new ActionWeights(0.9, 0.4, 1.0));
    }

    @Test
    void replayFromActionsRebuildsTheSameFinalSimilarity() {
        commit(1, 10, ActionTypeAvro.VIEW);
        commit(1, 10, ActionTypeAvro.LIKE);
        commit(2, 10, ActionTypeAvro.REGISTER);
        commit(1, 20, ActionTypeAvro.REGISTER);
        List<EventSimilarityAvro> original = commit(2, 20, ActionTypeAvro.LIKE);

        SimilarityAggregationService restarted = new SimilarityAggregationService(actionWeights);
        List<EventSimilarityAvro> latest = List.of();
        for (UserActionAvro item : List.of(
                action(2, 20, ActionTypeAvro.LIKE),
                action(1, 10, ActionTypeAvro.LIKE),
                action(2, 10, ActionTypeAvro.REGISTER),
                action(1, 20, ActionTypeAvro.REGISTER),
                action(1, 10, ActionTypeAvro.VIEW))) {
            var update = restarted.prepare(item);
            if (!update.similarities().isEmpty()) {
                latest = update.similarities();
            }
            restarted.commit(update);
        }
        assertEquals(original.get(0).getScore(), latest.get(0).getScore(), 0.000001);
        var repeat = restarted.prepare(action(2, 20, ActionTypeAvro.LIKE));
        assertTrue(repeat.similarities().isEmpty());
        assertEquals(original.get(0).getScore(), 1.6 / Math.sqrt(1.8 * 1.8), 0.000001);
    }

    private List<EventSimilarityAvro> commit(long user, long event, ActionTypeAvro actionType) {
        var update = service.prepare(action(user, event, actionType));
        service.commit(update);
        return update.similarities();
    }

    private UserActionAvro action(long user, long event, ActionTypeAvro actionType) {
        return UserActionAvro.newBuilder()
                .setUserId(user)
                .setEventId(event)
                .setActionType(actionType)
                .setTimestamp(Instant.ofEpochMilli(1_738_000_000_000L))
                .build();
    }
}

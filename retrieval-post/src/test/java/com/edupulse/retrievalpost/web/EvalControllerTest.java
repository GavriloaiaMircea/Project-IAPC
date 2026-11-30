package com.edupulse.retrievalpost.web;

import com.edupulse.retrievalpost.eval.EvalReport;
import com.edupulse.retrievalpost.eval.GoldenSet;
import com.edupulse.retrievalpost.eval.GoldenSetEvaluator;
import com.edupulse.retrievalpost.eval.GoldenSetLoader;
import com.edupulse.retrievalpost.support.TestProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class EvalControllerTest {

    private static final GoldenSet SET = new GoldenSet("test", List.of(new GoldenSet.Question("q1", "direct", "Q?",
            List.of(new GoldenSet.Criterion("a.pdf", "x")))));

    private GoldenSetEvaluator evaluator;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        evaluator = mock(GoldenSetEvaluator.class);
        GoldenSetLoader loader = mock(GoldenSetLoader.class);
        when(loader.load()).thenReturn(SET);
        EvalReport.Variant variant = new EvalReport.Variant(List.of(new EvalReport.CutoffMetrics(5, 1.0, 1.0)),
                new EvalReport.Percentiles(100, 120), null);
        when(evaluator.evaluate(any(), anyInt())).thenAnswer(call -> new EvalReport("test", 1, call.getArgument(1),
                null, 1.0, 0, variant, variant, Map.of(), List.of(), List.of()));
        mvc = MockMvcBuilders.standaloneSetup(
                        new EvalController(evaluator, loader, TestProperties.rerank("http://pre", "http://tei")))
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    @Test
    void usesTwentyCandidatesByDefault() throws Exception {
        mvc.perform(post("/eval"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.n").value(20))
                .andExpect(jsonPath("$.withRerank.metrics[0].mrr").value(1.0));

        verify(evaluator).evaluate(SET, 20);
    }

    @Test
    void acceptsAnotherN() throws Exception {
        mvc.perform(post("/eval").param("n", "10")).andExpect(status().isOk()).andExpect(jsonPath("$.n").value(10));

        verify(evaluator).evaluate(SET, 10);
    }

    @Test
    void rejectsNOutOfRange() throws Exception {
        mvc.perform(post("/eval").param("n", "21"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Parameter 'n' must be a whole number from 1 to 20"));

        verify(evaluator, never()).evaluate(any(), eq(21));
    }
}

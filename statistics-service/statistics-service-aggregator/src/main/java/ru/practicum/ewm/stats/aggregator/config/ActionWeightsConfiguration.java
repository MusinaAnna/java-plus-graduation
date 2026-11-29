package ru.practicum.ewm.stats.aggregator.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import ru.practicum.ewm.stats.avro.ActionWeights;

@Configuration
public class ActionWeightsConfiguration {

    @Bean
    public ActionWeights actionWeights(
            @Value("${recommendations.weights.view}") double view,
            @Value("${recommendations.weights.register}") double register,
            @Value("${recommendations.weights.like}") double like) {
        return new ActionWeights(view, register, like);
    }
}

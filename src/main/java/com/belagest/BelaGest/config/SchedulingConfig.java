package com.belagest.BelaGest.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Habilita o agendamento de tarefas: hoje, só a geração diária de despesas recorrentes. */
@Configuration
@EnableScheduling
@EnableConfigurationProperties(RecorrenciaProperties.class)
public class SchedulingConfig {
}

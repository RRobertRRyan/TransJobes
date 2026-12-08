package br.com.transjobes.epi.security;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

/**
 * RBAC (RNF.008):
 *  - CONSULTA   : apenas leitura (GET)
 *  - SOLICITANTE: leitura + abrir OS e solicitar materiais (sem reserva: a solicitação aguarda aprovação)
 *  - MANUTENCAO : leitura + frota/OS completas + requisições com reserva, edição, aprovação e cancelamento
 *  - ALMOXARIFE : tudo do almoxarifado (EPIs, funcionários, movimentações, biometria e retiradas) + OS
 *  - ADMIN      : tudo (inclui autorizar retiradas em contingência)
 *  - ENCARREGADO: só a própria equipe: lista de EPIs (sem preço), colaboradores da equipe, as solicitações da
 *                 equipe (com fotos) e o envio de novas. Sem valores, fornecedores, auditoria, frota ou dashboards.
 */
@Configuration
// liga o @PreAuthorize (segunda camada de autorização, ex.: PlanilhaController)
@org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
@RequiredArgsConstructor
@Slf4j
public class SecurityConfig {

    private final JwtAuthFilter jwtAuthFilter;

    /** Perfis com leitura geral (tudo exceto auditoria/biometria). O ENCARREGADO NÃO está aqui de propósito. */
    private static final String[] LEITURA = {"ADMIN", "ALMOXARIFE", "MANUTENCAO", "SOLICITANTE", "CONSULTA"};
    private static final String[] LEITURA_COM_ENCARREGADO = {"ADMIN", "ALMOXARIFE", "MANUTENCAO", "SOLICITANTE", "CONSULTA", "ENCARREGADO"};

    @Value("${app.cors.allowed-origins}")
    private String allowedOrigins;

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            .csrf(csrf -> csrf.disable())
            .cors(c -> c.configurationSource(corsConfigurationSource()))
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
            .authorizeHttpRequests(auth -> auth
                // despacho interno de erro (sendError 403/404...): sem isto o 403 virava 401 na página /error
                // (o JWT não é relido nesse despacho) e o frontend deslogava o usuário em vez de mostrar "sem permissão"
                .dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ERROR).permitAll()
                .requestMatchers("/api/auth/login", "/swagger-ui/**", "/swagger-ui.html", "/v3/api-docs/**").permitAll()
                // qualquer usuário logado: os próprios dados e a troca da própria senha
                .requestMatchers(HttpMethod.GET, "/api/auth/me").authenticated()
                .requestMatchers(HttpMethod.PUT, "/api/auth/senha").authenticated()
                // dados sensíveis (status biométrico e trilha de auditoria) só para o almoxarifado
                .requestMatchers(HttpMethod.GET, "/api/funcionarios/*/biometria", "/api/requisicoes/*/auditoria")
                    .hasAnyRole("ADMIN", "ALMOXARIFE")
                // planilhas (modelo, importação e relatórios com R$/fornecedor/CPF): só o almoxarifado.
                // O PlanilhaController repete a regra com @PreAuthorize (defesa em profundidade).
                .requestMatchers("/api/planilhas/**").hasAnyRole("ADMIN", "ALMOXARIFE")
                // ENCARREGADO: lista FECHADA de leituras. O serviço filtra pela equipe dele e os DTOs saem sem valores.
                .requestMatchers(HttpMethod.GET, "/api/epis", "/api/funcionarios", "/api/requisicoes",
                        "/api/requisicoes/setores", "/api/requisicoes/*", "/api/requisicoes/*/anexos/*")
                    .hasAnyRole(LEITURA_COM_ENCARREGADO)
                // demais leituras (dashboards, movimentações, frota, fichas com custo...): todos MENOS o encarregado
                .requestMatchers(HttpMethod.GET, "/api/**").hasAnyRole(LEITURA)
                // retirada (baixa de estoque) é exclusiva do almoxarifado
                .requestMatchers("/api/requisicoes/*/retirada/**").hasAnyRole("ADMIN", "ALMOXARIFE")
                // solicitação de equipe com fotos: o encarregado (e o almoxarifado, em nome de uma equipe)
                .requestMatchers(HttpMethod.POST, "/api/requisicoes/solicitacao").hasAnyRole("ENCARREGADO", "ADMIN", "ALMOXARIFE")
                // desistir do próprio pedido ainda não analisado (o serviço confere equipe e status)
                .requestMatchers(HttpMethod.POST, "/api/requisicoes/*/cancelar").hasAnyRole("ENCARREGADO", "ADMIN", "ALMOXARIFE", "MANUTENCAO")
                // abrir OS e pedir materiais: inclusive o operador (SOLICITANTE)
                .requestMatchers(HttpMethod.POST, "/api/frota/ordens", "/api/requisicoes")
                    .hasAnyRole("ADMIN", "ALMOXARIFE", "MANUTENCAO", "SOLICITANTE")
                // gestão de OS, frota e requisições (editar, aprovar, rejeitar, cancelar)
                .requestMatchers("/api/frota/**", "/api/requisicoes/**").hasAnyRole("ADMIN", "ALMOXARIFE", "MANUTENCAO")
                .requestMatchers("/api/**").hasAnyRole("ADMIN", "ALMOXARIFE")
                .anyRequest().authenticated())
            .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration cfg = new CorsConfiguration();
        List<String> origens = origensPermitidas(allowedOrigins);
        log.info("CORS: origens permitidas = {}", origens);
        cfg.setAllowedOriginPatterns(origens);
        cfg.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        cfg.setAllowedHeaders(List.of("*"));
        cfg.setExposedHeaders(List.of("Content-Disposition")); // nome do arquivo nas exportações .xlsx
        UrlBasedCorsConfigurationSource src = new UrlBasedCorsConfigurationSource();
        src.registerCorsConfiguration("/**", cfg);
        return src;
    }

    /**
     * Lê CORS_ORIGINS de forma tolerante: separa por vírgula, ponto e vírgula ou espaço, remove aspas
     * e a barra final ("https://site.vercel.app/" vira "https://site.vercel.app"), ignora itens vazios e
     * completa o protocolo que faltar ("site.vercel.app" vira "https://site.vercel.app").
     * Aceita curinga de subdomínio, ex.: https://*.vercel.app (prévias da Vercel).
     */
    static List<String> origensPermitidas(String valor) {
        if (valor == null) return List.of();
        return Arrays.stream(valor.split("[,;\\s]+"))
                .map(o -> o.trim().replaceAll("^[\"']+|[\"']+$", "").replaceAll("/+$", ""))
                .filter(o -> !o.isEmpty())
                // "trans-jobes.vercel.app" sem protocolo: assume https (localhost: http)
                .map(o -> o.contains("://") ? o : (o.startsWith("localhost") ? "http://" : "https://") + o)
                .distinct()
                .toList();
    }
}

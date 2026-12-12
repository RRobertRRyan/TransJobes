package br.com.transjobes.epi.exception;

import br.com.transjobes.epi.security.LimiteTentativasLogin.MuitasTentativasException;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Respostas de erro padronizadas e SEM detalhes internos: nada de stack trace, nome de tabela/coluna,
 * SQL ou mensagem de exceção de biblioteca. O detalhe técnico fica só no log do servidor.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    public record Erro(LocalDateTime timestamp, int status, String mensagem, Map<String, String> campos) {}

    @ExceptionHandler(RecursoNaoEncontradoException.class)
    public ResponseEntity<Erro> naoEncontrado(RecursoNaoEncontradoException ex) {
        return resposta(HttpStatus.NOT_FOUND, ex.getMessage(), null);
    }

    @ExceptionHandler(RegraNegocioException.class)
    public ResponseEntity<Erro> regra(RegraNegocioException ex) {
        return resposta(HttpStatus.UNPROCESSABLE_ENTITY, ex.getMessage(), ex.getCampos());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Erro> validacao(MethodArgumentNotValidException ex) {
        Map<String, String> campos = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors()
                .forEach(fe -> campos.put(fe.getField(), fe.getDefaultMessage()));
        return resposta(HttpStatus.BAD_REQUEST, "Dados inválidos", campos);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Erro> integridade(DataIntegrityViolationException ex) {
        log.warn("Violação de integridade: {}", ex.getMostSpecificCause().getMessage());
        return resposta(HttpStatus.CONFLICT, "Registro duplicado ou vinculado a outros dados", null);
    }

    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<Erro> credenciais(BadCredentialsException ex) {
        return resposta(HttpStatus.UNAUTHORIZED, "E-mail ou senha inválidos", null);
    }

    @ExceptionHandler(MuitasTentativasException.class)
    public ResponseEntity<Erro> muitasTentativas(MuitasTentativasException ex) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header("Retry-After", String.valueOf(ex.getMinutos() * 60))
                .body(new Erro(LocalDateTime.now(), 429, ex.getMessage(), null));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Erro> acessoNegado(AccessDeniedException ex) {
        return resposta(HttpStatus.FORBIDDEN, "Seu perfil não tem permissão para esta operação", null);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class, ConstraintViolationException.class,
            HttpMediaTypeNotSupportedException.class})
    public ResponseEntity<Erro> requisicaoInvalida(Exception ex) {
        return resposta(HttpStatus.BAD_REQUEST, "Requisição inválida", null);
    }

    @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class)
    public ResponseEntity<Erro> arquivoGrande(Exception ex) {
        return resposta(HttpStatus.PAYLOAD_TOO_LARGE, "Arquivo grande demais: fotos até 5 MB cada, planilhas até 20 MB", null);
    }

    @ExceptionHandler({org.springframework.web.multipart.MultipartException.class,
            org.springframework.web.multipart.support.MissingServletRequestPartException.class})
    public ResponseEntity<Erro> multipartInvalido(Exception ex) {
        return resposta(HttpStatus.BAD_REQUEST, "Envio de arquivo inválido", null);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Erro> metodo(HttpRequestMethodNotSupportedException ex) {
        return resposta(HttpStatus.METHOD_NOT_ALLOWED, "Método não suportado", null);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Erro> rotaInexistente(NoResourceFoundException ex) {
        return resposta(HttpStatus.NOT_FOUND, "Recurso não encontrado", null);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Erro> status(ResponseStatusException ex) {
        HttpStatus st = HttpStatus.resolve(ex.getStatusCode().value());
        return resposta(st != null ? st : HttpStatus.INTERNAL_SERVER_ERROR, st != null ? st.getReasonPhrase() : "Erro", null);
    }

    /** Qualquer outra falha: 500 genérico para o cliente, detalhe completo só no log. */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Erro> inesperado(Exception ex) {
        log.error("Erro inesperado", ex);
        return resposta(HttpStatus.INTERNAL_SERVER_ERROR, "Erro interno. Tente novamente ou contate o suporte.", null);
    }

    private ResponseEntity<Erro> resposta(HttpStatus status, String msg, Map<String, String> campos) {
        return ResponseEntity.status(status).body(new Erro(LocalDateTime.now(), status.value(), msg, campos));
    }
}

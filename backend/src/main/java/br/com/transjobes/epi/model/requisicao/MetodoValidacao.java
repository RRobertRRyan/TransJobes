package br.com.transjobes.epi.model.requisicao;

/** Como o colaborador foi autenticado na retirada. */
public enum MetodoValidacao {
    /** Reconhecimento facial ao vivo, comparado com o descritor cadastrado. */
    FACIAL,
    /** Fallback auditado: PIN do colaborador + senha de um supervisor + justificativa. */
    CONTINGENCIA
}

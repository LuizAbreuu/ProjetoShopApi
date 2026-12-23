package com.luizshop.api.order;

/**
 * Pagamento recebido que não pôde ser aceito e exige análise manual, com possível reembolso.
 */
public enum PaymentIssue {

	/** O pagamento chegou depois que o pedido foi cancelado e o estoque, devolvido. */
	PAID_AFTER_CANCELLATION,

	/** Valor, moeda ou sessão de pagamento diferentes dos registrados no pedido. */
	PAYMENT_MISMATCH

}

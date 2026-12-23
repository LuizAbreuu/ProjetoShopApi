package com.luizshop.api.order;

import java.time.Duration;

import com.luizshop.api.order.CheckoutGateway.SessionStatus;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Libera o estoque de pedidos pendentes que não receberão mais nenhum aviso: os que ficaram sem página de
 * pagamento por uma queda da aplicação e os que expiraram sem que o webhook chegasse.
 */
@Component
class OrderRecovery {

	/** Tempo para o webhook de expiração chegar antes de consultar o provedor. */
	private static final Duration WEBHOOK_MARGIN = Duration.ofMinutes(5);

	private static final Logger log = LoggerFactory.getLogger(OrderRecovery.class);

	private final OrderService orders;

	private final CheckoutGateway gateway;

	OrderRecovery(OrderService orders, CheckoutGateway gateway) {
		this.orders = orders;
		this.gateway = gateway;
	}

	@Scheduled(initialDelayString = "${orders.recovery-interval}", fixedDelayString = "${orders.recovery-interval}")
	void recover() {
		for (var id : orders.findAbandoned()) {
			attempt(id, () -> {
				orders.cancelWithoutCheckout(id);
				log.warn("Pedido {} cancelado: ficou sem página de pagamento", id);
			});
		}
		if (gateway.isAvailable()) {
			for (var order : orders.findOverdue(WEBHOOK_MARGIN)) {
				attempt(order.id(), () -> reconcile(order.id(), order.sessionId()));
			}
		}
	}

	private void reconcile(long id, String sessionId) {
		var status = gateway.status(sessionId);
		if (status == SessionStatus.EXPIRED) {
			orders.expireCheckout(id, sessionId);
			log.warn("Pedido {} cancelado: a sessão expirou e o webhook não chegou", id);
		}
		else if (status == SessionStatus.COMPLETE) {
			// Só o webhook, com assinatura válida, marca o pedido como pago.
			log.error("Pedido {} continua pendente, mas a sessão {} foi concluída: reenvie o evento no Stripe", id,
					sessionId);
		}
	}

	private static void attempt(long id, Runnable action) {
		try {
			action.run();
		}
		catch (RuntimeException ex) {
			log.error("Falha ao recuperar o pedido {}", id, ex);
		}
	}

	@Configuration(proxyBeanMethods = false)
	@EnableScheduling
	static class SchedulingConfig {

	}

}

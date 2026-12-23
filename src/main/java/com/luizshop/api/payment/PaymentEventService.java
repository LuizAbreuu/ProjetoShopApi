package com.luizshop.api.payment;

import java.sql.Timestamp;
import java.time.Clock;

import com.luizshop.api.order.OrderService;
import com.stripe.model.checkout.Session;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class PaymentEventService {

	static final String COMPLETED = "checkout.session.completed";

	static final String EXPIRED = "checkout.session.expired";

	private static final Logger log = LoggerFactory.getLogger(PaymentEventService.class);

	private final JdbcClient jdbc;

	private final OrderService orders;

	private final Clock clock;

	PaymentEventService(JdbcClient jdbc, OrderService orders, Clock clock) {
		this.jdbc = jdbc;
		this.orders = orders;
		this.clock = clock;
	}

	/**
	 * O registro do evento e o efeito no pedido são gravados juntos: uma repetição é ignorada, e um evento que
	 * falhou não fica registrado e será processado quando o Stripe o reenviar.
	 */
	@Transactional
	public void process(String eventId, String type, Session session) {
		if (!register(eventId, type, session)) {
			log.info("Evento {} já processado", eventId);
			return;
		}
		var orderId = parseOrderId(session.getClientReferenceId());
		if (orderId == null) {
			log.error("Evento {} ({}) sem pedido correspondente: sessão {}", eventId, type, session.getId());
		}
		else if (EXPIRED.equals(type)) {
			orders.expireCheckout(orderId, session.getId());
		}
		else if ("paid".equals(session.getPaymentStatus())) {
			orders.confirmPayment(orderId, session.getId(), session.getAmountTotal(), session.getCurrency());
		}
		else {
			log.error("Sessão {} do pedido {} concluída sem pagamento confirmado: {}", session.getId(), orderId,
					session.getPaymentStatus());
		}
	}

	private boolean register(String eventId, String type, Session session) {
		return jdbc.sql("""
				INSERT INTO payment_events (event_id, type, order_reference, checkout_session_id, payment_intent_id,
					amount_total, currency, received_at)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?)
				ON CONFLICT (event_id) DO NOTHING""")
			.params(eventId, type, session.getClientReferenceId(), session.getId(), session.getPaymentIntent(),
					session.getAmountTotal(), session.getCurrency(), Timestamp.from(clock.instant()))
			.update() == 1;
	}

	private static Long parseOrderId(String reference) {
		try {
			return Long.valueOf(reference);
		}
		catch (NumberFormatException ex) {
			return null;
		}
	}

}

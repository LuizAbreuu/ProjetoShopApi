package com.luizshop.api.payment;

import com.luizshop.api.order.CheckoutGateway;
import com.stripe.StripeClient;
import com.stripe.exception.StripeException;
import com.stripe.net.RequestOptions;
import com.stripe.param.checkout.SessionCreateParams;
import com.stripe.param.checkout.SessionCreateParams.LineItem;

class StripeCheckoutGateway implements CheckoutGateway {

	private final StripeClient client;

	private final String frontendUrl;

	StripeCheckoutGateway(StripeClient client, String frontendUrl) {
		this.client = client;
		this.frontendUrl = frontendUrl;
	}

	@Override
	public boolean isAvailable() {
		return true;
	}

	@Override
	public CheckoutSession create(CheckoutRequest request) {
		var orderId = String.valueOf(request.orderId());
		var orderUrl = frontendUrl + "/orders/" + orderId;
		var params = SessionCreateParams.builder()
			.setMode(SessionCreateParams.Mode.PAYMENT)
			.addAllowedPaymentMethodType(SessionCreateParams.AllowedPaymentMethodType.CARD)
			// Com a conversão de moeda, o valor confirmado no webhook poderia não ser em reais.
			.setAdaptivePricing(SessionCreateParams.AdaptivePricing.builder().setEnabled(false).build())
			.setLocale(SessionCreateParams.Locale.PT_BR)
			.setClientReferenceId(orderId)
			.setExpiresAt(request.expiresAt().getEpochSecond())
			.setSuccessUrl(orderUrl + "?checkout=success")
			.setCancelUrl(orderUrl + "?checkout=canceled");
		request.lines().forEach(line -> params.addLineItem(lineItem(line)));
		var options = RequestOptions.builder().setIdempotencyKey("luizshop-order-" + orderId + "-"
				+ request.expiresAt().getEpochSecond()).build();
		return call(() -> {
			var session = client.v1().checkout().sessions().create(params.build(), options);
			return new CheckoutSession(session.getId(), session.getUrl());
		});
	}

	@Override
	public void expire(String sessionId) {
		call(() -> client.v1().checkout().sessions().expire(sessionId));
	}

	@Override
	public SessionStatus status(String sessionId) {
		return call(() -> SessionStatus
			.valueOf(client.v1().checkout().sessions().retrieve(sessionId).getStatus().toUpperCase()));
	}

	private static LineItem lineItem(Line line) {
		return LineItem.builder()
			.setQuantity((long) line.quantity())
			.setPriceData(LineItem.PriceData.builder()
				.setCurrency("brl")
				.setUnitAmount(line.unitPrice().movePointRight(2).longValueExact())
				.setProductData(LineItem.PriceData.ProductData.builder().setName(line.title()).build())
				.build())
			.build();
	}

	private interface StripeCall<T> {

		T execute() throws StripeException;

	}

	private static <T> T call(StripeCall<T> call) {
		try {
			return call.execute();
		}
		catch (StripeException ex) {
			throw new IllegalStateException("Falha na chamada ao Stripe", ex);
		}
	}

}

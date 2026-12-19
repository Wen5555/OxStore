package com.team.shop.service;

import com.team.shop.domain.BusinessTime;
import com.team.shop.domain.ProductStatus;
import com.team.shop.domain.SellingMode;
import com.team.shop.dto.agent.AgentFeedProduct;
import com.team.shop.dto.agent.AgentFeedResponse;
import com.team.shop.entity.Product;
import com.team.shop.repository.ProductRepository;
import org.jsoup.Jsoup;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.math.RoundingMode;
import java.util.Collections;
import java.util.List;
import java.util.Map;

@Service
public class AgentFeedService {
    private static final Logger log = LoggerFactory.getLogger(AgentFeedService.class);
    /** Free-form custom items are listed but cannot be bought through the protocol (line items are only {id, quantity}). */
    static final String CUSTOMIZATION_HINT = " 需回 Web 端下单";

    private final ProductRepository products;
    private final String publicBaseUrl;

    public AgentFeedService(ProductRepository products,
                            @Value("${agent.public-base-url:${PLATFORM_BASE_URL:}}") String publicBaseUrl) {
        this.products = products;
        this.publicBaseUrl = publicBaseUrl == null ? "" : publicBaseUrl.trim();
    }

    public AgentFeedResponse page(int page, int size) {
        // Hibernate takes the row offset as an int; a page far beyond the end is simply an empty page with the real total.
        if ((long) (page - 1) * size > Integer.MAX_VALUE) {
            long total = products.findAgentFeed(ProductStatus.ONLINE, SellingMode.FIXED_PRICE, java.math.BigInteger.ZERO,
                    PageRequest.of(0, 1)).getTotalElements();
            return new AgentFeedResponse(List.of(), total, page, size);
        }
        Page<Product> result = products.findAgentFeed(ProductStatus.ONLINE, SellingMode.FIXED_PRICE, java.math.BigInteger.ZERO,
                PageRequest.of(page - 1, size));
        List<AgentFeedProduct> items = result.getContent().stream().map(this::toProduct).toList();
        return new AgentFeedResponse(items, result.getTotalElements(), page, size);
    }

    private AgentFeedProduct toProduct(Product product) {
        long cents = product.getPrice().movePointRight(2).setScale(0, RoundingMode.UNNECESSARY).longValueExact();
        String category = product.getCategory() == null ? "" : product.getCategory().getName();
        String description = Jsoup.parse(product.getDescription() == null ? "" : product.getDescription()).text();
        if (product.isRequiresCustomization()) description += CUSTOMIZATION_HINT;
        return new AgentFeedProduct(
                String.valueOf(product.getId()), product.getSku(), product.getName(), cents, product.getStock(), category,
                description,
                product.getImages().stream().map(image -> publicImageUrl(image.getImagePath())).toList(),
                attributesOf(product),
                BusinessTime.toIsoUtc(product.getPublishedAt()),
                BusinessTime.toIsoUtc(product.getUpdatedAt()));
    }

    /** One product with unreadable attributes must not break the whole page: it is listed with {} and a warning. */
    private Map<String, String> attributesOf(Product product) {
        try {
            return product.getAttributes();
        } catch (IllegalStateException ex) {
            log.warn("Agent feed: product {} has unreadable attributes_json, listed with {{}}: {}", product.getId(), ex.getMessage());
            return Collections.emptyMap();
        }
    }

    private String publicImageUrl(String imagePath) {
        String path = imagePath == null ? "" : imagePath.trim();
        if (path.startsWith("http://") || path.startsWith("https://")) return path;
        String filename = path.substring(path.lastIndexOf('/') + 1);
        String base = publicBaseUrl.isBlank() ? "" : publicBaseUrl.replaceAll("/+$", "");
        return base + "/api/images/" + filename;
    }
}

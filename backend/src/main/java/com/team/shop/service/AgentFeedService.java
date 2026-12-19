package com.team.shop.service;

import com.team.shop.domain.ProductStatus;
import com.team.shop.domain.SellingMode;
import com.team.shop.dto.agent.AgentFeedProduct;
import com.team.shop.dto.agent.AgentFeedResponse;
import com.team.shop.entity.Product;
import com.team.shop.repository.ProductRepository;
import org.jsoup.Jsoup;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.math.RoundingMode;
import java.util.List;

@Service
public class AgentFeedService {
    private final ProductRepository products;
    private final String publicBaseUrl;

    public AgentFeedService(ProductRepository products,
                            @Value("${agent.public-base-url:${PLATFORM_BASE_URL:}}") String publicBaseUrl) {
        this.products = products;
        this.publicBaseUrl = publicBaseUrl == null ? "" : publicBaseUrl.trim();
    }

    public AgentFeedResponse page(int page, int size) {
        Page<Product> result = products.findAgentFeed(ProductStatus.ONLINE, SellingMode.FIXED_PRICE, java.math.BigInteger.ZERO,
                PageRequest.of(page - 1, size));
        List<AgentFeedProduct> items = result.getContent().stream().map(this::toProduct).toList();
        return new AgentFeedResponse(items, result.getTotalElements(), page, size);
    }

    private AgentFeedProduct toProduct(Product product) {
        long cents = product.getPrice().movePointRight(2).setScale(0, RoundingMode.UNNECESSARY).longValueExact();
        String category = product.getCategory() == null ? "" : product.getCategory().getName();
        return new AgentFeedProduct(
                product.getId(), product.getSku(), product.getName(), cents, product.getStock(), category,
                Jsoup.parse(product.getDescription() == null ? "" : product.getDescription()).text(),
                product.getImages().stream().map(image -> publicImageUrl(image.getImagePath())).toList(),
                product.getAttributes(), product.isRequiresCustomization(), product.getSellingMode().name(),
                product.getUpdatedAt().atZone(java.time.ZoneId.systemDefault()).withZoneSameInstant(java.time.ZoneOffset.UTC).toOffsetDateTime().toString());
    }

    private String publicImageUrl(String imagePath) {
        String path = imagePath == null ? "" : imagePath.trim();
        if (path.startsWith("http://") || path.startsWith("https://")) return path;
        String filename = path.substring(path.lastIndexOf('/') + 1);
        String base = publicBaseUrl.isBlank() ? "" : publicBaseUrl.replaceAll("/+$", "");
        return base + "/api/images/" + filename;
    }
}

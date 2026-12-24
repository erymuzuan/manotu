using Gimano.Api.Services;
using Gimano.Core.Community;
using Gimano.Core.Contracts;
using Gimano.Core.Data;
using Gimano.Core.Domain;
using Gimano.Core.Geo;
using Gimano.Core.Infrastructure;
using Gimano.Core.Search;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.Configuration;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Logging.Abstractions;
using Npgsql;

namespace Gimano.Tests;

/// <summary>
/// Nearby places, reverse geocoding and the search used while OpenSearch is down, against a real PostGIS (GIMANO_PG_TEST, see
/// backend/tests/postgres-it.ps1). Skipped without a database.
/// </summary>
public sealed class PostgresIntegrationNearbyPlacesTests : IAsyncLifetime
{
    private const double Lat = 3.1196, Lng = 101.6214;
    private NpgsqlDataSource? _ds;
    private string? _dbName, _admin;

    public async ValueTask InitializeAsync()
    {
        _admin = Environment.GetEnvironmentVariable("GIMANO_PG_TEST");
        if (string.IsNullOrEmpty(_admin)) return;
        _dbName = "gimano_it_" + Guid.NewGuid().ToString("N")[..12];
        await ExecuteAsync($"CREATE DATABASE {_dbName}");
        _ds = GimanoDb.BuildDataSource(new NpgsqlConnectionStringBuilder(_admin) { Database = _dbName }.ConnectionString);
        await using var db = NewDb();
        await db.Database.MigrateAsync();
        static Place P(string id, string name, double east, params (string, string)[] tags) => new()
        {
            Id = id, Name = name, Category = PlaceCategory.Fuel, OsmType = "node",
            Location = new GeoPoint(Lat, Lng + east).ToPoint(), Tags = tags.ToDictionary(t => t.Item1, t => t.Item2),
        };
        db.Places.AddRange(
            P("n1", "Petronas SS2", 0.0001),
            P("n2", "Shell Reopened", 0.0002, ("manotu:closed", "no"), ("old_name", "Caltex Lama")),
            P("n3", "Esso Closed", 0.0001, ("manotu:closed", "yes"), ("old_name", "Caltex Tutup")),
            P("n4", "BHP", 0.02, ("manotu:locality", "Bandar Baru Bangi")));
        await db.SaveChangesAsync();
    }

    public async ValueTask DisposeAsync()
    {
        if (_ds is null) return;
        await _ds.DisposeAsync();
        NpgsqlConnection.ClearAllPools();
        await ExecuteAsync($"DROP DATABASE IF EXISTS {_dbName} WITH (FORCE)");
    }

    private async Task ExecuteAsync(string sql)
    {
        await using var c = new NpgsqlConnection(_admin);
        await c.OpenAsync();
        await using var cmd = new NpgsqlCommand(sql, c);
        await cmd.ExecuteNonQueryAsync();
    }

    private GimanoDbContext NewDb()
    {
        var o = new DbContextOptionsBuilder<GimanoDbContext>();
        GimanoDb.Configure(o, _ds!);
        return new GimanoDbContext(o.Options);
    }

    /// <summary>The real services, with an OpenSearch address where nothing listens.</summary>
    private (PlaceService Places, SearchService Search) Services(GimanoDbContext db)
    {
        var config = new ConfigurationBuilder().AddInMemoryCollection(new Dictionary<string, string?>
        {
            ["OpenSearch:Url"] = "http://127.0.0.1:9", ["OpenSearch:TimeoutSeconds"] = "2",
        }).Build();
        var sp = new ServiceCollection().AddLogging().AddGimanoSearch(config).AddScoped(_ => NewDb()).BuildServiceProvider();
        var (index, scopes, clock) = (sp.GetRequiredService<PlaceSearchIndex>(), sp.GetRequiredService<IServiceScopeFactory>(), TimeProvider.System);
        var places = new PlaceService(db, index, clock, NullLogger<PlaceService>.Instance,
            new IssueDirectory(scopes, clock, NullLogger<IssueDirectory>.Instance), new AuthorHandles(new byte[32]));
        return (places, new SearchService(index, new AliasStore(config, NullLogger<AliasStore>.Instance),
            new AreaDirectory(scopes, clock, NullLogger<AreaDirectory>.Instance), places, db, new GeoLookup(db, new(clock), clock), clock,
            NullLogger<SearchService>.Instance));
    }

    [Fact]
    public async Task Nearby_lists_open_places_nearest_first_without_closed_ones()
    {
        if (_ds is null) { Assert.Skip("GIMANO_PG_TEST not set"); return; }
        await using var db = NewDb();
        var ct = TestContext.Current.CancellationToken;
        var fuel = await Services(db).Places.NearbyAsync(new GeoPoint(Lat, Lng), PlaceCategory.Fuel, 500, 10, null, ct);
        Assert.Equal(["n1", "n2"], fuel.Select(p => p.Id));
    }

    [Fact]
    public async Task Reverse_geocoding_lists_what_is_next_to_the_point()
    {
        if (_ds is null) { Assert.Skip("GIMANO_PG_TEST not set"); return; }
        await using var db = NewDb();
        var r = await Services(db).Search.ReverseAsync(new GeoPoint(Lat, Lng), "en", null, TestContext.Current.CancellationToken);
        Assert.Equal(["n1", "n2"], r.Nearby!.Select(p => p.Id));
        Assert.Contains("Petronas SS2", r.Label);
    }

    [Theory]
    [InlineData("petronas", "n1")]
    [InlineData("caltex", "n2")]    // former name; the closed station with the same former name stays hidden
    [InlineData("bangi", "n4")]     // town from the tags
    public async Task Search_works_while_opensearch_is_down(string q, string expected)
    {
        if (_ds is null) { Assert.Skip("GIMANO_PG_TEST not set"); return; }
        await using var db = NewDb();
        var hits = await Services(db).Places.SearchAsync(new SearchQuery(q, Lat, Lng), TestContext.Current.CancellationToken);
        Assert.Equal([expected], hits.Select(h => h.Id));
    }
}
